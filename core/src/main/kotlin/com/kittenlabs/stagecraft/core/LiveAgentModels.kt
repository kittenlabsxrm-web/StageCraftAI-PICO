package com.kittenlabs.stagecraft.core

import java.net.HttpURLConnection
import java.net.URL

enum class LlmProvider(
    val displayName: String,
    val shortName: String,
    val defaultModel: String,
    val defaultEndpoint: String,
) {
    ANTHROPIC(
        displayName = "Anthropic Claude",
        shortName = "Anthropic",
        defaultModel = "claude-sonnet-4-6",
        defaultEndpoint = "https://api.anthropic.com/v1/messages",
    ),
    OPENAI(
        displayName = "OpenAI GPT",
        shortName = "OpenAI",
        defaultModel = "gpt-5.2",
        defaultEndpoint = "https://api.openai.com/v1/chat/completions",
    ),
}

// Holds runtime BYOK settings in memory only. Never logged or persisted to disk.
data class LiveAgentConfig(
    val provider: LlmProvider = LlmProvider.ANTHROPIC,
    val apiKey: String = "",
    val model: String = provider.defaultModel,
    val endpointUrl: String = provider.defaultEndpoint,
    val customPrompt: String = "",
    val timeoutMs: Int = 25_000,
    val maxTurns: Int = 8,
) {
    override fun toString(): String =
        "LiveAgentConfig(provider=$provider, apiKey=${if (apiKey.isBlank()) "<empty>" else "***"}, " +
            "model=$model, endpointUrl=$endpointUrl, customPromptLen=${customPrompt.length}, " +
            "timeoutMs=$timeoutMs, maxTurns=$maxTurns)"
}

data class HttpResponse(val statusCode: Int, val body: String)

interface LlmHttpTransport {
    fun postJson(
        url: String,
        headers: Map<String, String>,
        bodyJson: String,
        timeoutMs: Int,
    ): HttpResponse
}

class LiveAgentException(val code: String, message: String, cause: Throwable? = null) :
    Exception(message, cause)

class JdkHttpTransport : LlmHttpTransport {
    override fun postJson(
        url: String,
        headers: Map<String, String>,
        bodyJson: String,
        timeoutMs: Int,
    ): HttpResponse {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            for ((k, v) in headers) {
                conn.setRequestProperty(k, v)
            }
            val payload = bodyJson.toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(payload.size)
            conn.outputStream.use { it.write(payload) }

            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            HttpResponse(statusCode = status, body = body)
        } catch (t: Throwable) {
            throw LiveAgentException(
                code = "NETWORK_ERROR",
                message = "Network error: ${t.message ?: t::class.java.simpleName}",
                cause = t,
            )
        } finally {
            conn.disconnect()
        }
    }
}
