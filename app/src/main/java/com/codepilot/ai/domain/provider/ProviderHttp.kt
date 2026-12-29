package com.codepilot.ai.domain.provider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** URL normalisation for the supported provider dialects (pure, unit-tested). */
object ProviderUrls {

    fun trimmed(base: String): String = base.trim().trimEnd('/')

    fun chatCompletionsUrl(baseUrl: String, defaultBase: String): String {
        val base = trimmed(baseUrl.ifBlank { defaultBase })
        return when {
            base.endsWith("/chat/completions") -> base
            base.endsWith("/v1") -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }
    }

    fun responsesUrl(baseUrl: String, defaultBase: String): String {
        val base = trimmed(baseUrl.ifBlank { defaultBase })
        return when {
            base.endsWith("/responses") -> base
            base.endsWith("/v1") -> "$base/responses"
            else -> "$base/v1/responses"
        }
    }

    fun messagesUrl(baseUrl: String, defaultBase: String): String {
        val base = trimmed(baseUrl.ifBlank { defaultBase })
        return when {
            base.endsWith("/v1/messages") -> base
            base.endsWith("/messages") -> base
            base.endsWith("/v1") -> "$base/messages"
            else -> "$base/v1/messages"
        }
    }

    fun modelsUrl(baseUrl: String, defaultBase: String): String {
        val base = trimmed(baseUrl.ifBlank { defaultBase })
        return when {
            base.endsWith("/models") -> base
            base.endsWith("/v1") -> "$base/models"
            else -> "$base/v1/models"
        }
    }

    /**
     * Phase 2 providers must be HTTPS, with one deliberate exception: plain
     * HTTP to loopback or RFC1918 (.local mDNS) addresses the user typed
     * themselves — e.g. a local OpenCode server or a PC bridge on the home
     * network. Publicly-routed HTTP is always rejected so credentials are
     * never sent in cleartext over the internet.
     */
    fun requireSecure(url: String): String {
        val lower = url.lowercase()
        val privateLan = lower.startsWith("http://127.0.0.1") ||
            lower.startsWith("http://10.") ||
            lower.startsWith("http://192.168.") ||
            (16..31).any { lower.startsWith("http://172.$it.") } ||
            lower.startsWith("http://localhost") ||
            lower.startsWith("http://[::1]") ||
            lower.substringAfter("http://", "").substringBefore('/').substringBefore(':').endsWith(".local")
        require(lower.startsWith("https://") || privateLan) {
            "Refusing insecure provider URL (https required, except loopback/LAN you configured): $url"
        }
        return url
    }
}

/**
 * Shared OkHttp transport for provider adapters.
 *
 * Streaming reads are cancellable (the OkHttp call is cancelled when the
 * collector goes away), bodies are size-capped for low-RAM devices, and
 * HTTP/network failures are classified into [ProviderException] with a
 * retryable flag instead of leaking raw exceptions into the orchestrator.
 */
class ProviderHttp(private val client: OkHttpClient) {

    /** Stream raw response lines (SSE or NDJSON producers both work). */
    fun streamLines(request: Request): Flow<String> = channelFlow {
        val call = client.newCall(request)
        launch(Dispatchers.IO) {
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val errorBody = runCatching { response.body?.string() }.getOrNull().orEmpty().take(600)
                        close(
                            ProviderException(
                                message = "HTTP ${response.code}${if (errorBody.isBlank()) "" else ": $errorBody"}",
                                retryable = response.code == 429 || response.code >= 500,
                                httpCode = response.code
                            )
                        )
                        return@launch
                    }
                    val source = response.body?.source()
                        ?: throw ProviderException("Empty response body", retryable = false)
                    var bytes = 0L
                    while (isActive) {
                        val line = source.readUtf8Line() ?: break
                        bytes += line.length + 1
                        if (bytes > MAX_STREAM_BYTES) {
                            close(ProviderException("Response exceeded the 8 MB safety cap", retryable = false))
                            return@launch
                        }
                        val result = trySend(line)
                        if (result.isClosed || result.isFailure) break
                    }
                    close()
                }
            } catch (e: IOException) {
                if (isActive) {
                    close(ProviderException("Network error: ${e.message ?: e.javaClass.simpleName}", retryable = true))
                } else {
                    close()
                }
            } catch (e: Exception) {
                if (isActive) close(e) else close()
            }
        }
        awaitClose { call.cancel() }
    }

    /** Execute a request and return the whole body (used for probes/non-streaming calls). */
    suspend fun executeText(request: Request): String = withContext(Dispatchers.IO) {
        val call = client.newCall(request)
        try {
            call.execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw ProviderException(
                        message = "HTTP ${response.code}${if (body.isBlank()) "" else ": ${body.take(600)}"}",
                        retryable = response.code == 429 || response.code >= 500,
                        httpCode = response.code
                    )
                }
                body
            }
        } catch (e: ProviderException) {
            throw e
        } catch (e: IOException) {
            throw ProviderException("Network error: ${e.message ?: e.javaClass.simpleName}", retryable = true)
        }
    }

    private companion object {
        const val MAX_STREAM_BYTES = 8_000_000L
    }
}

/** MediaType shared by all JSON POST adapters. */
val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

