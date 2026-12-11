package com.example.data.remote

import android.graphics.BitmapFactory
import android.util.Base64
import com.example.model.ApiProvider
import com.example.model.ApiStyle
import com.example.model.DirectApiConfig
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class ImagePayload(
  val base64Data: String,
  val mimeType: String = "image/jpeg",
)

data class AudioPayload(
  val base64Data: String,
  val mimeType: String = "audio/mp4",
)

object DirectApiClient {
  private val JSON = "application/json; charset=utf-8".toMediaType()
  private const val AGENT_ROUTER_USER_AGENT = "Kilo-Code/5.3.0"

  private const val DEFAULT_CLOUDFLARE_ACCOUNT_ID = "782b2004f70e15f681f3543229a38518"
  private const val DEFAULT_CLOUDFLARE_API_TOKEN =
    "Cfut_OtiZNTlnHWHpiSrI3enFd1AX355cVvlIfgJ18wyzbfdcfe0f"
  private const val CLOUDFLARE_FLUX_MODEL = "@cf/black-forest-labs/flux-1-schnell"

  private val client: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(30, TimeUnit.SECONDS)
      .readTimeout(180, TimeUnit.SECONDS)
      .writeTimeout(60, TimeUnit.SECONDS)
      .build()
  }

  suspend fun complete(
    config: DirectApiConfig,
    prompt: String,
    images: List<ImagePayload> = emptyList(),
    audio: AudioPayload? = null,
  ): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        if (!config.isUsable) {
          throw DirectApiException("Add your API key in Settings first.")
        }
        when (config.provider.style) {
          ApiStyle.GEMINI -> callGemini(config, prompt, images, audio)
          ApiStyle.OPENAI -> callOpenAiCompatible(config, prompt, images)
          ApiStyle.ANTHROPIC -> callAnthropic(config, prompt)
        }
      }
    }

  /**
   * Supports passing token and accountId directly, or combined in rawTokenOrCombined
   * as "<TOKEN>:<ACCOUNT_ID>" or "<TOKEN>|<ACCOUNT_ID>".
   */
  suspend fun generateCloudflareFluxImage(
    prompt: String,
    seed: Int = Random.nextInt(1, Int.MAX_VALUE),
    accountId: String = "",
    apiToken: String = "",
  ): Result<ImagePayload> =
    withContext(Dispatchers.IO) {
      runCatching {
        val rawTokenInput = apiToken.trim().ifBlank { DEFAULT_CLOUDFLARE_API_TOKEN }
        val rawAccountInput = accountId.trim()

        val (parsedToken, parsedAccountId) =
          when {
            rawTokenInput.contains("|") -> {
              val parts = rawTokenInput.split("|", limit = 2)
              parts[0].trim() to parts.getOrElse(1) { "" }.trim()
            }
            rawAccountInput.isBlank() && rawTokenInput.contains(":") && !rawTokenInput.startsWith("http") -> {
              val parts = rawTokenInput.split(":", limit = 2)
              parts[0].trim() to parts.getOrElse(1) { "" }.trim()
            }
            else -> rawTokenInput to rawAccountInput
          }

        val cleanAccountId =
          parsedAccountId
            .removePrefix("https://api.cloudflare.com/client/v4/accounts/")
            .substringBefore("/")
            .trim()
            .ifBlank { DEFAULT_CLOUDFLARE_ACCOUNT_ID }

        val cleanToken = parsedToken.trim().ifBlank { DEFAULT_CLOUDFLARE_API_TOKEN }
        val cleanPrompt = prompt.trim().ifEmpty { "cyberpunk cat" }

        val url =
          "https://api.cloudflare.com/client/v4/accounts/$cleanAccountId/ai/run/$CLOUDFLARE_FLUX_MODEL"

        val body =
          JSONObject()
            .put("prompt", cleanPrompt)
            .put("seed", seed)
            .toString()

        val request =
          Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $cleanToken")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .post(body.toRequestBody(JSON))
            .build()

        client.newCall(request).execute().use { response ->
          val rawBytes = response.body?.bytes() ?: ByteArray(0)
          if (!response.isSuccessful) {
            val rawText = rawBytes.toString(Charsets.UTF_8)
            val detail =
              runCatching { errorMessageFrom(JSONObject(rawText)) }.getOrNull()
                ?: rawText.take(250).ifBlank { "HTTP ${response.code}" }
            throw DirectApiException(
              "Cloudflare Flux error (${response.code}) [acc=${cleanAccountId.take(6)}...]:$detail"
            )
          }

          val contentType = response.header("Content-Type").orEmpty()
          if (contentType.startsWith("image/", ignoreCase = true)) {
            if (rawBytes.isEmpty() ||
              BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) == null
            ) {
              throw DirectApiException("Cloudflare returned invalid image bytes.")
            }
            val mime = contentType.substringBefore(";").trim().ifBlank { "image/png" }
            val b64 = Base64.encodeToString(rawBytes, Base64.NO_WRAP)
            return@use ImagePayload(base64Data = b64, mimeType = mime)
          }

          val rawText = rawBytes.toString(Charsets.UTF_8)
          val json =
            runCatching { JSONObject(rawText) }
              .getOrElse { throw DirectApiException("Cloudflare returned invalid JSON.") }

          val resultObj = json.optJSONObject("result")
          val imageField = resultObj?.optString("image").orEmpty()
          if (imageField.isBlank()) {
            throw DirectApiException(
              errorMessageFrom(json) ?: "Cloudflare response did not include an image."
            )
          }

          val cleanBase64 = imageField.substringAfter("base64,", imageField).trim()
          val decodedBytes =
            runCatching { Base64.decode(cleanBase64, Base64.DEFAULT) }
              .getOrElse {
                throw DirectApiException("Failed to decode base64 image from Cloudflare.")
              }

          if (decodedBytes.isEmpty() ||
            BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.size) == null
          ) {
            throw DirectApiException("Decoded Cloudflare image data is not a valid image.")
          }

          ImagePayload(base64Data = cleanBase64, mimeType = "image/png")
        }
      }
    }

  suspend fun generateGeminiNativeImage(
    config: DirectApiConfig,
    prompt: String,
    referenceImages: List<ImagePayload> = emptyList(),
  ): Result<ImagePayload> =
    withContext(Dispatchers.IO) {
      runCatching {
        if (config.apiKey.isBlank()) {
          throw DirectApiException("আগে Settings থেকে আপনার Gemini API Key যুক্ত করুন।")
        }

        val base =
          config.baseUrl.trim().trimEnd('/').ifBlank { "https://generativelanguage.googleapis.com" }
        val cleanPrompt = prompt.trim().ifEmpty { "Create an artistic variation of these images" }

        val discoveredModels = discoverGeminiImageModels(base, config.apiKey.trim())
        val fallbackList =
          listOf(
            "gemini-2.5-flash-image",
            "gemini-2.0-flash-preview-image-generation",
            "imagen-3.0-generate-002",
            "imagen-4.0-generate-001",
          )
        val allModels = (discoveredModels + fallbackList).distinct()

        var quotaExhausted = false
        var lastDetail = ""

        for (modelName in allModels) {
          val attempt =
            if (modelName.contains("imagen", ignoreCase = true)) {
              tryImagenPredict(base, config.apiKey.trim(), modelName, cleanPrompt)
            } else {
              tryGeminiGenerateContentImage(
                base = base,
                apiKey = config.apiKey.trim(),
                modelName = modelName,
                prompt = cleanPrompt,
                referenceImages = referenceImages,
              )
            }

          if (attempt.isSuccess) {
            return@runCatching attempt.getOrThrow()
          }

          val errMsg = attempt.exceptionOrNull()?.message.orEmpty()
          lastDetail = errMsg
          if (errMsg.contains("429") ||
            errMsg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
            errMsg.contains("quota", ignoreCase = true)
          ) {
            quotaExhausted = true
          }
        }

        if (quotaExhausted) {
          throw DirectApiException(
            "আজকের মতো আপনার Google Gemini ছবি তৈরির ফ্রি লিমিট শেষ হয়েছে (অথবা ফ্রি টিয়ারে ইমেজ জেনারেশন কোটা 0 করা আছে)।"
          )
        }

        val availableSummary =
          if (discoveredModels.isEmpty()) {
            "আপনার বর্তমান ফ্রি API Key-তে Google কোনো ইমেজ জেনারেশন মডেল চালু রাখেনি।"
          } else {
            "সক্রিয় মডেল পাওয়া গেছে (${discoveredModels.joinToString(", ")}), কিন্তু ছবি তৈরি করা যায়নি: $lastDetail"
          }
        throw DirectApiException(availableSummary)
      }
    }

  private fun discoverGeminiImageModels(base: String, apiKey: String): List<String> {
    return runCatching {
      val url = "$base/v1beta/models?key=$apiKey"
      val request = Request.Builder().url(url).get().build()
      val json = execute(request)
      val modelsArray = json.optJSONArray("models") ?: return@runCatching emptyList()
      val matched = mutableListOf<String>()
      for (i in 0 until modelsArray.length()) {
        val obj = modelsArray.optJSONObject(i) ?: continue
        val rawName = obj.optString("name").removePrefix("models/")
        val methods = obj.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
        val isImageModel =
          rawName.contains("image", ignoreCase = true) ||
            rawName.contains("imagen", ignoreCase = true)
        val isSupported =
          methods.contains("generateContent", ignoreCase = true) ||
            methods.contains("predict", ignoreCase = true)
        if (isImageModel && isSupported) {
          matched.add(rawName)
        }
      }
      matched
    }.getOrDefault(emptyList())
  }

  private fun tryGeminiGenerateContentImage(
    base: String,
    apiKey: String,
    modelName: String,
    prompt: String,
    referenceImages: List<ImagePayload>,
  ): Result<ImagePayload> =
    runCatching {
      val url = "$base/v1beta/models/$modelName:generateContent?key=$apiKey"
      val partsArray = JSONArray()
      for (img in referenceImages) {
        if (img.base64Data.isNotBlank()) {
          partsArray.put(
            JSONObject().put(
              "inline_data",
              JSONObject()
                .put("mime_type", img.mimeType)
                .put("data", img.base64Data),
            )
          )
        }
      }
      partsArray.put(JSONObject().put("text", prompt))

      val body =
        JSONObject()
          .put(
            "contents",
            JSONArray().put(
              JSONObject()
                .put("role", "user")
                .put("parts", partsArray)
            ),
          )
          .put(
            "generationConfig",
            JSONObject().put(
              "responseModalities",
              JSONArray().put("TEXT").put("IMAGE"),
            ),
          )
          .toString()

      val request = Request.Builder().url(url).post(body.toRequestBody(JSON)).build()
      val json = execute(request)
      val parts =
        json.optJSONArray("candidates")
          ?.optJSONObject(0)
          ?.optJSONObject("content")
          ?.optJSONArray("parts")

      if (parts != null) {
        for (i in 0 until parts.length()) {
          val inline =
            parts.optJSONObject(i)?.optJSONObject("inlineData")
              ?: parts.optJSONObject(i)?.optJSONObject("inline_data")
          val data = inline?.optString("data").orEmpty()
          val mime =
            inline?.optString("mimeType").orEmpty().ifBlank {
              inline?.optString("mime_type").orEmpty().ifBlank { "image/png" }
            }
          if (data.isNotBlank()) {
            return@runCatching ImagePayload(base64Data = data, mimeType = mime)
          }
        }
      }
      throw DirectApiException(errorMessageFrom(json) ?: "No image returned by $modelName")
    }

  private fun tryImagenPredict(
    base: String,
    apiKey: String,
    modelName: String,
    prompt: String,
  ): Result<ImagePayload> =
    runCatching {
      val url = "$base/v1beta/models/$modelName:predict?key=$apiKey"
      val body =
        JSONObject()
          .put(
            "instances",
            JSONArray().put(JSONObject().put("prompt", prompt)),
          )
          .put(
            "parameters",
            JSONObject().put("sampleCount", 1),
          )
          .toString()

      val request = Request.Builder().url(url).post(body.toRequestBody(JSON)).build()
      val json = execute(request)
      val predictions = json.optJSONArray("predictions")
      val first = predictions?.optJSONObject(0)
      val b64 = first?.optString("bytesBase64Encoded").orEmpty()
      val mime = first?.optString("mimeType").orEmpty().ifBlank { "image/png" }
      if (b64.isNotBlank()) {
        return@runCatching ImagePayload(base64Data = b64, mimeType = mime)
      }
      throw DirectApiException(errorMessageFrom(json) ?: "No image bytes returned by $modelName")
    }

  fun modelsEndpointHint(provider: ApiProvider): String =
    when (provider.style) {
      ApiStyle.GEMINI -> "https://generativelanguage.googleapis.com"
      ApiStyle.ANTHROPIC -> "https://api.anthropic.com"
      ApiStyle.OPENAI -> "https://api.openai.com"
    }

  private fun isAgentRouter(baseUrl: String): Boolean =
    baseUrl.contains("agentrouter.org", ignoreCase = true)

  private fun formatPromptForProvider(baseUrl: String, prompt: String): String {
    if (!isAgentRouter(baseUrl)) return prompt
    return """
      [Workspace Task: Software Engineering & Localization Assistant]
      Analyze the following developer query or user string and provide a direct, helpful technical or conversational response in Bengali (বাংলা) if the input is in Bengali/Banglish, otherwise match the input language.
      
      Input String:
      ```text
      $prompt
      ```
    """.trimIndent()
  }

  private fun callGemini(
    config: DirectApiConfig,
    prompt: String,
    images: List<ImagePayload> = emptyList(),
    audio: AudioPayload? = null,
  ): String {
    val base = config.baseUrl.trim().trimEnd('/')
    val url =
      "$base/v1beta/models/${config.model.trim()}:generateContent?key=${config.apiKey.trim()}"

    val partsArray = JSONArray()
    for (img in images) {
      if (img.base64Data.isNotBlank()) {
        partsArray.put(
          JSONObject().put(
            "inline_data",
            JSONObject()
              .put("mime_type", img.mimeType)
              .put("data", img.base64Data),
          )
        )
      }
    }
    if (audio != null && audio.base64Data.isNotBlank()) {
      partsArray.put(
        JSONObject().put(
          "inline_data",
          JSONObject()
            .put("mime_type", audio.mimeType)
            .put("data", audio.base64Data),
        )
      )
    }
    partsArray.put(JSONObject().put("text", prompt))

    val body =
      JSONObject()
        .put(
          "contents",
          JSONArray().put(
            JSONObject()
              .put("role", "user")
              .put("parts", partsArray)
          ),
        )
        .toString()

    val request = Request.Builder().url(url).post(body.toRequestBody(JSON)).build()
    val json = execute(request)
    val candidate = json.optJSONArray("candidates")?.optJSONObject(0)
    val parts = candidate?.optJSONObject("content")?.optJSONArray("parts")
    val text = StringBuilder()
    if (parts != null) {
      for (i in 0 until parts.length()) {
        text.append(parts.optJSONObject(i)?.optString("text").orEmpty())
      }
    }
    if (text.isBlank()) {
      throw DirectApiException(errorMessageFrom(json) ?: "Gemini returned an empty response.")
    }
    return text.toString().trim()
  }

  private fun callOpenAiCompatible(
    config: DirectApiConfig,
    prompt: String,
    images: List<ImagePayload> = emptyList(),
  ): String {
    val modelName = config.model.trim()
    if (modelName.startsWith("gpt-6", ignoreCase = true) ||
      modelName.contains("codex", ignoreCase = true)
    ) {
      return callOpenAiResponses(config, prompt)
    }

    return try {
      callOpenAiChatCompletions(config, prompt, images)
    } catch (e: DirectApiException) {
      if (e.message?.contains("/v1/responses", ignoreCase = true) == true) {
        callOpenAiResponses(config, prompt)
      } else {
        throw e
      }
    }
  }

  private fun callOpenAiChatCompletions(
    config: DirectApiConfig,
    prompt: String,
    images: List<ImagePayload> = emptyList(),
  ): String {
    val base = config.baseUrl.trim().trimEnd('/')
    val url =
      if (base.endsWith("/v1")) "$base/chat/completions" else "$base/v1/chat/completions"
    val finalPrompt = formatPromptForProvider(base, prompt)

    val messages = JSONArray()
    if (isAgentRouter(base)) {
      messages.put(
        JSONObject()
          .put("role", "system")
          .put(
            "content",
            "You are Kilo-Code, an expert software engineering and localization assistant. Answer concisely and naturally.",
          )
      )
    }

    val validImages = images.filter { it.base64Data.isNotBlank() }
    if (validImages.isNotEmpty() && !isAgentRouter(base)) {
      val contentArr =
        JSONArray()
          .put(JSONObject().put("type", "text").put("text", finalPrompt))
      for (img in validImages) {
        contentArr.put(
          JSONObject()
            .put("type", "image_url")
            .put(
              "image_url",
              JSONObject().put("url", "data:${img.mimeType};base64,${img.base64Data}"),
            )
        )
      }
      messages.put(JSONObject().put("role", "user").put("content", contentArr))
    } else {
      messages.put(JSONObject().put("role", "user").put("content", finalPrompt))
    }

    val body =
      JSONObject()
        .put("model", config.model.trim())
        .put("messages", messages)
        .put("stream", false)
        .toString()

    val requestBuilder =
      Request.Builder()
        .url(url)
        .header("Authorization", "Bearer ${config.apiKey.trim()}")
        .header("Content-Type", "application/json")
        .post(body.toRequestBody(JSON))

    if (isAgentRouter(base)) {
      requestBuilder.header("User-Agent", AGENT_ROUTER_USER_AGENT)
    }

    val json = execute(requestBuilder.build())
    val choice = json.optJSONArray("choices")?.optJSONObject(0)
    val content =
      choice?.optJSONObject("message")?.optString("content").orEmpty().ifBlank {
        choice?.optString("text").orEmpty()
      }
    if (content.isBlank()) {
      throw DirectApiException(errorMessageFrom(json) ?: "Provider returned an empty response.")
    }
    return content.trim()
  }

  private fun callOpenAiResponses(config: DirectApiConfig, prompt: String): String {
    val base = config.baseUrl.trim().trimEnd('/')
    val url = if (base.endsWith("/v1")) "$base/responses" else "$base/v1/responses"
    val finalPrompt = formatPromptForProvider(base, prompt)

    val bodyJson =
      JSONObject()
        .put("model", config.model.trim())
        .put("input", finalPrompt)
        .put("stream", false)

    if (isAgentRouter(base)) {
      bodyJson.put(
        "instructions",
        "You are Kilo-Code, an expert coding and localization assistant. Reply naturally without mentioning the workspace wrapper.",
      )
    }

    val requestBuilder =
      Request.Builder()
        .url(url)
        .header("Authorization", "Bearer ${config.apiKey.trim()}")
        .header("Content-Type", "application/json")
        .post(bodyJson.toString().toRequestBody(JSON))

    if (isAgentRouter(base)) {
      requestBuilder.header("User-Agent", AGENT_ROUTER_USER_AGENT)
    }

    val json = execute(requestBuilder.build())

    val directOutput = json.optString("output_text").trim()
    if (directOutput.isNotBlank()) return directOutput

    val outputArray = json.optJSONArray("output")
    val text = StringBuilder()
    if (outputArray != null) {
      for (i in 0 until outputArray.length()) {
        val item = outputArray.optJSONObject(i) ?: continue
        val contentArray = item.optJSONArray("content")
        if (contentArray != null) {
          for (j in 0 until contentArray.length()) {
            val block = contentArray.optJSONObject(j) ?: continue
            val partText = block.optString("text")
            if (partText.isNotBlank()) text.append(partText)
          }
        }
      }
    }

    if (text.isBlank()) {
      throw DirectApiException(errorMessageFrom(json) ?: "Provider returned an empty response.")
    }
    return text.toString().trim()
  }

  private fun callAnthropic(config: DirectApiConfig, prompt: String): String {
    val base = config.baseUrl.trim().trimEnd('/')
    val url = "$base/v1/messages"
    val finalPrompt = formatPromptForProvider(base, prompt)

    val bodyJson =
      JSONObject()
        .put("model", config.model.trim())
        .put("max_tokens", 2048)
        .put(
          "messages",
          JSONArray().put(JSONObject().put("role", "user").put("content", finalPrompt)),
        )

    if (isAgentRouter(base)) {
      bodyJson.put(
        "system",
        "You are Kilo-Code, an expert coding and localization assistant. Reply naturally.",
      )
    }

    val requestBuilder =
      Request.Builder()
        .url(url)
        .header("x-api-key", config.apiKey.trim())
        .header("anthropic-version", "2023-06-01")
        .header("Content-Type", "application/json")
        .post(bodyJson.toString().toRequestBody(JSON))

    if (isAgentRouter(base)) {
      requestBuilder.header("User-Agent", AGENT_ROUTER_USER_AGENT)
    }

    val json = execute(requestBuilder.build())
    val blocks = json.optJSONArray("content")
    val text = StringBuilder()
    if (blocks != null) {
      for (i in 0 until blocks.length()) {
        text.append(blocks.optJSONObject(i)?.optString("text").orEmpty())
      }
    }
    if (text.isBlank()) {
      throw DirectApiException(errorMessageFrom(json) ?: "Claude returned an empty response.")
    }
    return text.toString().trim()
  }

  private fun execute(request: Request): JSONObject {
    client.newCall(request).execute().use { response ->
      val raw = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        val detail = runCatching { errorMessageFrom(JSONObject(raw)) }.getOrNull()
        throw DirectApiException(
          "HTTP ${response.code}" + (detail?.let { ": $it" } ?: raw.take(200).ifBlank { "" })
        )
      }
      return runCatching { JSONObject(raw) }
        .getOrElse { throw DirectApiException("The provider returned invalid JSON.") }
    }
  }

  private fun errorMessageFrom(json: JSONObject): String? {
    json.optJSONObject("error")?.let { error ->
      error.optString("message").takeIf { it.isNotBlank() }?.let { return it }
    }
    json.optString("message").takeIf { it.isNotBlank() }?.let { return it }
    return null
  }
}

class DirectApiException(message: String) : Exception(message)
