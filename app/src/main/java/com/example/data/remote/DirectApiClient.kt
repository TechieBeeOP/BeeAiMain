package com.example.data.remote

import com.example.model.ApiProvider
import com.example.model.ApiStyle
import com.example.model.DirectApiConfig
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Calls a third-party chat API with a key the user entered in Settings.
 * Requests are sent only to the provider configured by the user.
 */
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

  suspend fun complete(config: DirectApiConfig, prompt: String): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        if (!config.isUsable) {
          throw DirectApiException("Add a provider, a model name and an API key in Settings first.")
        }
        when (config.provider.style) {
          ApiStyle.GEMINI -> callGemini(config, prompt)
          ApiStyle.OPENAI -> callOpenAiCompatible(config, prompt)
          ApiStyle.ANTHROPIC -> callAnthropic(config, prompt)
        }
      }
    }

  fun modelsEndpointHint(provider: ApiProvider): String =
    when (provider.style) {
      ApiStyle.GEMINI -> "https://generativelanguage.googleapis.com"
      ApiStyle.ANTHROPIC -> "https://api.anthropic.com"
      ApiStyle.OPENAI -> "https://api.openai.com"
    }

  private fun callGemini(config: DirectApiConfig, prompt: String): String {
    val base = config.baseUrl.trim().trimEnd('/')
    val url =
      "$base/v1beta/models/${config.model.trim()}:generateContent?key=${config.apiKey.trim()}"
    val body =
      JSONObject()
        .put(
          "contents",
          JSONArray().put(
            JSONObject()
              .put("role", "user")
              .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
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

  private fun callOpenAiCompatible(config: DirectApiConfig, prompt: String): String {
    val modelName = config.model.trim()
    // gpt-6 বা codex সিরিজের মডেল সরাসরি /v1/responses এন্ডপয়েন্ট ব্যবহার করে
    if (modelName.startsWith("gpt-6", ignoreCase = true) ||
      modelName.contains("codex", ignoreCase = true)
    ) {
      return callOpenAiResponses(config, prompt)
    }

    return try {
      callOpenAiChatCompletions(config, prompt)
    } catch (e: DirectApiException) {
      // সার্ভার যদি /v1/responses ব্যবহার করতে বলে, তবে স্বয়ংক্রিয়ভাবে সেখানে রিট্রাই করবে
      if (e.message?.contains("/v1/responses", ignoreCase = true) == true) {
        callOpenAiResponses(config, prompt)
      } else {
        throw e
      }
    }
  }

  private fun callOpenAiChatCompletions(config: DirectApiConfig, prompt: String): String {
    val base = config.baseUrl.trim().trimEnd('/')
    val url =
      if (base.endsWith("/v1")) "$base/chat/completions" else "$base/v1/chat/completions"
    val body =
      JSONObject()
        .put("model", config.model.trim())
        .put(
          "messages",
          JSONArray().put(JSONObject().put("role", "user").put("content", prompt)),
        )
        .put("stream", false)
        .toString()

    val requestBuilder =
      Request.Builder()
        .url(url)
        .header("Authorization", "Bearer ${config.apiKey.trim()}")
        .header("Content-Type", "application/json")
        .post(body.toRequestBody(JSON))

    if (base.contains("agentrouter.org", ignoreCase = true)) {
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
    val body =
      JSONObject()
        .put("model", config.model.trim())
        .put("input", prompt)
        .put("stream", false)
        .toString()

    val requestBuilder =
      Request.Builder()
        .url(url)
        .header("Authorization", "Bearer ${config.apiKey.trim()}")
        .header("Content-Type", "application/json")
        .post(body.toRequestBody(JSON))

    if (base.contains("agentrouter.org", ignoreCase = true)) {
      requestBuilder.header("User-Agent", AGENT_ROUTER_USER_AGENT)
    }

    val json = execute(requestBuilder.build())

    // Responses API থেকে আউটপুট টেক্সট বের করা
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
    val body =
      JSONObject()
        .put("model", config.model.trim())
        .put("max_tokens", 2048)
        .put(
          "messages",
          JSONArray().put(JSONObject().put("role", "user").put("content", prompt)),
        )
        .toString()

    val requestBuilder =
      Request.Builder()
        .url(url)
        .header("x-api-key", config.apiKey.trim())
        .header("anthropic-version", "2023-06-01")
        .header("Content-Type", "application/json")
        .post(body.toRequestBody(JSON))

    if (base.contains("agentrouter.org", ignoreCase = true)) {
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
