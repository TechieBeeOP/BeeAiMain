package com.example.data.remote

import com.example.model.ApiProvider
import com.example.model.ApiStyle
import com.example.model.DirectApiConfig
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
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
    image: ImagePayload? = null,
    audio: AudioPayload? = null,
  ): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        if (!config.isUsable) {
          throw DirectApiException("Add a provider, a model name and an API key in Settings first.")
        }
        when (config.provider.style) {
          ApiStyle.GEMINI -> callGemini(config, prompt, image, audio)
          ApiStyle.OPENAI -> callOpenAiCompatible(config, prompt, image)
          ApiStyle.ANTHROPIC -> callAnthropic(config, prompt)
        }
      }
    }

  suspend fun generateFreeImageUrl(
    prompt: String,
    referenceImage: ImagePayload? = null,
    visionConfig: DirectApiConfig? = null,
  ): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val basePrompt = prompt.trim().ifEmpty { "Create a creative variation of this image" }

        val finalImagePrompt =
          if (referenceImage != null &&
            referenceImage.base64Data.isNotBlank() &&
            visionConfig != null &&
            visionConfig.isUsable
          ) {
            val visionInstruction =
              """
              Analyze the attached reference image in detail (subject, pose, facial expression, clothing, colors, lighting, camera angle, and artistic style).
              Then combine it with the user's request: "$basePrompt"
              Output ONLY a single, highly detailed English image generation prompt (max 90 words) that recreates or modifies the reference image according to the user's request. Do not include any explanations, markdown, or extra text.
              """.trimIndent()

            runCatching {
              when (visionConfig.provider.style) {
                ApiStyle.GEMINI -> callGemini(visionConfig, visionInstruction, referenceImage, null)
                ApiStyle.OPENAI ->
                  callOpenAiCompatible(visionConfig, visionInstruction, referenceImage)
                else -> basePrompt
              }
            }.getOrDefault(basePrompt).trim().removeSurrounding("\"")
          } else {
            basePrompt
          }

        val encoded = URLEncoder.encode(finalImagePrompt, "UTF-8")
        val seed = (System.currentTimeMillis() % 100000).toInt()
        val candidateUrls =
          listOf(
            "https://image.pollinations.ai/prompt/$encoded?width=1024&height=1024&seed=$seed&model=flux&nologo=true",
            "https://image.pollinations.ai/prompt/$encoded?width=1024&height=1024&seed=$seed&model=turbo&nologo=true",
            "https://image.pollinations.ai/prompt/$encoded?width=768&height=768&seed=$seed&nologo=true",
          )

        var lastError = "Image server unavailable"
        for (url in candidateUrls) {
          val request = Request.Builder().url(url).get().build()
          val ok =
            runCatching {
              client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                  true
                } else {
                  lastError = "HTTP ${response.code}"
                  false
                }
              }
            }.getOrDefault(false)
          if (ok) return@runCatching url
        }
        throw DirectApiException("Image server error: $lastError")
      }
    }

  suspend fun generateNativeGeminiImageBase64(
    config: DirectApiConfig,
    prompt: String,
    referenceImage: ImagePayload? = null,
  ): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val base = config.baseUrl.trim().trimEnd('/')
        val url =
          "$base/v1beta/models/${config.model.trim()}:generateContent?key=${config.apiKey.trim()}"

        val partsArray = JSONArray()
        if (referenceImage != null && referenceImage.base64Data.isNotBlank()) {
          partsArray.put(
            JSONObject().put(
              "inline_data",
              JSONObject()
                .put("mime_type", referenceImage.mimeType)
                .put("data", referenceImage.base64Data),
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
            val inline = parts.optJSONObject(i)?.optJSONObject("inlineData")
              ?: parts.optJSONObject(i)?.optJSONObject("inline_data")
            val data = inline?.optString("data").orEmpty()
            if (data.isNotBlank()) return@runCatching data
          }
        }
        throw DirectApiException("No native image returned by model.")
      }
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
    image: ImagePayload? = null,
    audio: AudioPayload? = null,
  ): String {
    val base = config.baseUrl.trim().trimEnd('/')
    val url =
      "$base/v1beta/models/${config.model.trim()}:generateContent?key=${config.apiKey.trim()}"

    val partsArray = JSONArray()
    if (image != null && image.base64Data.isNotBlank()) {
      partsArray.put(
        JSONObject().put(
          "inline_data",
          JSONObject()
            .put("mime_type", image.mimeType)
            .put("data", image.base64Data),
        )
      )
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
    image: ImagePayload? = null,
  ): String {
    val modelName = config.model.trim()
    if (modelName.startsWith("gpt-6", ignoreCase = true) ||
      modelName.contains("codex", ignoreCase = true)
    ) {
      return callOpenAiResponses(config, prompt)
    }

    return try {
      callOpenAiChatCompletions(config, prompt, image)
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
    image: ImagePayload? = null,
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
          .put("content", "You are Kilo-Code, an expert software engineering and localization assistant. Answer concisely and naturally.")
      )
    }

    if (image != null && image.base64Data.isNotBlank() && !isAgentRouter(base)) {
      val contentArr =
        JSONArray()
          .put(JSONObject().put("type", "text").put("text", finalPrompt))
          .put(
            JSONObject()
              .put("type", "image_url")
              .put(
                "image_url",
                JSONObject().put("url", "data:${image.mimeType};base64,${image.base64Data}"),
              )
          )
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
        "You are Kilo-Code, an expert coding and localization assistant. Reply naturally without mentioning the workspace wrapper."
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
        "You are Kilo-Code, an expert coding and localization assistant. Reply naturally."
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
