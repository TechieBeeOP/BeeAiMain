package com.example.beeai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

data class ImagePayload(
    val mimeType: String,
    val base64Data: String,
    val bitmap: Bitmap? = null
)

object CloudflareImageConfig {
    const val ACCOUNT_ID = "782b2004f70e15f681f3543229a38518"
    const val API_TOKEN = "Cfut_B8I1fS1Gr0HzENAsAL7T3Mv98Ddv1OrLh6Fh520nbe476d9b"
    const val MODEL_ID = "@cf/black-forest-labs/flux-1-schnell"

    val endpointUrl: String
        get() = "https://api.cloudflare.com/client/v4/accounts/$ACCOUNT_ID/ai/run/$MODEL_ID"
}

class DirectApiClient(
    private val geminiApiKey: String = ""
) {

    fun bitmapToImagePayload(bitmap: Bitmap, mimeType: String = "image/jpeg", quality: Int = 90): ImagePayload {
        val stream = ByteArrayOutputStream()
        val format = if (mimeType.equals("image/png", ignoreCase = true)) {
            Bitmap.CompressFormat.PNG
        } else {
            Bitmap.CompressFormat.JPEG
        }
        bitmap.compress(format, quality, stream)
        val base64 = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        return ImagePayload(
            mimeType = mimeType,
            base64Data = base64,
            bitmap = bitmap
        )
    }

    suspend fun generateImageWithCloudflare(
        prompt: String,
        seed: Int = Random.nextInt(1, Int.MAX_VALUE)
    ): Result<ImagePayload> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(CloudflareImageConfig.endpointUrl)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 30_000
                readTimeout = 90_000
                doOutput = true
                setRequestProperty("Authorization", "Bearer ${CloudflareImageConfig.API_TOKEN}")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }

            val requestJson = JSONObject().apply {
                put("prompt", prompt)
                put("seed", seed)
            }.toString()

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(requestJson)
                writer.flush()
            }

            val code = connection.responseCode
            if (code !in 200..299) {
                val errorText = connection.errorStream?.let { stream ->
                    BufferedReader(InputStreamReader(stream)).use { it.readText() }
                } ?: "HTTP Error $code"
                return@withContext Result.failure(Exception("Cloudflare API Error ($code): $errorText"))
            }

            val contentType = connection.contentType ?: ""
            val rawBytes = connection.inputStream.use { it.readBytes() }

            if (contentType.startsWith("image/")) {
                val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                    ?: return@withContext Result.failure(Exception("Failed to decode binary image response"))
                val base64 = Base64.encodeToString(rawBytes, Base64.NO_WRAP)
                return@withContext Result.success(
                    ImagePayload(
                        mimeType = contentType.substringBefore(";").ifBlank { "image/png" },
                        base64Data = base64,
                        bitmap = bmp
                    )
                )
            }

            val responseString = rawBytes.toString(Charsets.UTF_8)
            val json = JSONObject(responseString)
            val resultObj = json.optJSONObject("result")
            val rawBase64 = resultObj?.optString("image").orEmpty()

            if (rawBase64.isBlank()) {
                return@withContext Result.failure(Exception("Cloudflare response did not contain result.image: $responseString"))
            }

            val cleanBase64 = rawBase64.substringAfter("base64,", rawBase64).trim()
            val decodedBytes = Base64.decode(cleanBase64, Base64.DEFAULT)
            val bitmap = BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.size)
                ?: return@withContext Result.failure(Exception("Failed to decode base64 image into Bitmap"))

            Result.success(
                ImagePayload(
                    mimeType = "image/png",
                    base64Data = cleanBase64,
                    bitmap = bitmap
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun sendGeminiMessage(
        prompt: String,
        images: List<ImagePayload> = emptyList(),
        model: String = "gemini-2.5-flash"
    ): Result<String> = withContext(Dispatchers.IO) {
        if (geminiApiKey.isBlank()) {
            return@withContext Result.failure(Exception("Gemini API key is missing"))
        }

        var connection: HttpURLConnection? = null
        try {
            val endpoint =
                "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$geminiApiKey"
            val url = URL(endpoint)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 30_000
                readTimeout = 60_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }

            val partsArray = JSONArray()
            if (prompt.isNotBlank()) {
                partsArray.put(JSONObject().put("text", prompt))
            }
            for (img in images) {
                val inlineData = JSONObject().apply {
                    put("mime_type", img.mimeType)
                    put("data", img.base64Data)
                }
                partsArray.put(JSONObject().put("inline_data", inlineData))
            }

            val contentObj = JSONObject().put("parts", partsArray)
            val body = JSONObject().put("contents", JSONArray().put(contentObj)).toString()

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }

            val code = connection.responseCode
            if (code !in 200..299) {
                val err = connection.errorStream?.let { stream ->
                    BufferedReader(InputStreamReader(stream)).use { it.readText() }
                } ?: "HTTP $code"
                return@withContext Result.failure(Exception("Gemini API Error ($code): $err"))
            }

            val respText = connection.inputStream.use { stream ->
                BufferedReader(InputStreamReader(stream)).use { it.readText() }
            }
            val respJson = JSONObject(respText)
            val candidates = respJson.optJSONArray("candidates")
            val firstPart = candidates
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)

            val replyText = firstPart?.optString("text").orEmpty()
            if (replyText.isBlank()) {
                Result.failure(Exception("Empty text response from Gemini: $respText"))
            } else {
                Result.success(replyText)
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }
}
