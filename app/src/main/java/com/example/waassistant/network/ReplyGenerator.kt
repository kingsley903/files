package com.example.waassistant.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ChatTurn(val role: String, val content: String)

object ReplyGenerator {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun generateReply(
        apiBaseUrl: String,
        apiKey: String,
        modelName: String,
        systemPrompt: String,
        history: List<ChatTurn>
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiBaseUrl.isNotBlank()) { "API base URL is empty" }
            require(apiKey.isNotBlank()) { "API key is empty" }
            require(modelName.isNotBlank()) { "Model name is empty" }
            require(history.isNotEmpty()) { "No message to reply to" }

            val messages = JSONArray()
            if (systemPrompt.isNotBlank()) {
                messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
            }
            history.forEach { turn ->
                messages.put(JSONObject().put("role", turn.role).put("content", turn.content))
            }
            val payload = JSONObject()
                .put("model", modelName)
                .put("messages", messages)

            val request = Request.Builder()
                .url(apiBaseUrl)
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}: ${body.take(200)}")
                }
                val text = JSONObject(body)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                    .trim()
                if (text.isBlank()) throw IOException("API returned an empty reply")
                text
            }
        }
    }
}
