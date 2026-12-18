package com.paths.tatakae.eren

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

const val MODEL = "claude-opus-5-5"

enum class Fault { BAD_KEY, BILLING, NO_ACCESS, RATE_LIMIT, OVERLOADED, NO_NETWORK, DROPPED, REJECTED }

/** [early] means the request was turned away before any output, so sending it again repeats nothing. */
class ClaudeException(
    val fault: Fault,
    detail: String = "",
    val retryAfter: Int? = null,
    val early: Boolean = false,
) : Exception(detail)

/** A finished response. [broken] maps a tool call id to input that was not valid JSON. */
class Reply(val content: List<JsonObject>, val stop: String, val broken: Map<String, String>) {
    val text get() = content.filter { it.type == "text" }.joinToString("") { it.str("text").orEmpty() }

    /** If another model took over mid-reply, calls and thinking from before the switch must not be used or sent back. */
    val usable: List<JsonObject>
        get() {
            val switch = content.indexOfLast { it.type == "fallback" }
            return content.filterIndexed { i, b -> i >= switch || b.type == "text" || b.type == "fallback" }
        }
    val calls get() = usable.filter { it.type == "tool_use" }
}

internal val JsonObject.type get() = str("type")
internal fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonObject.obj(key: String) = this[key] as? JsonObject

class ClaudeClient(private val base: String = "https://api.anthropic.com") {
    private val io = Dispatchers.IO.asExecutor()

    /** Streams one message. Retries once when the service turns the request away before any output. */
    suspend fun send(key: String, body: JsonObject, onText: (String) -> Unit): Reply {
        val first = try {
            return attempt(key, body, onText)
        } catch (e: ClaudeException) {
            e
        }
        val wait = first.retryAfter ?: 2
        if (first.fault !in setOf(Fault.RATE_LIMIT, Fault.OVERLOADED) || !first.early || wait > 8) throw first
        delay(wait * 1000L)
        return attempt(key, body, onText)
    }

    /** A free request that checks both the key and access to the model. */
    suspend fun verify(key: String) = call(key, "/v1/models/$MODEL") { conn, _ -> check(conn) }

    private suspend fun attempt(key: String, body: JsonObject, onText: (String) -> Unit): Reply =
        call(key, "/v1/messages") { conn, active ->
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("content-type", "application/json")
            conn.setRequestProperty("accept", "text/event-stream")
            // Android asks for gzip by default, which can hold back a stream until a block fills.
            conn.setRequestProperty("accept-encoding", "identity")
            conn.setRequestProperty("anthropic-beta", "server-side-fallback-2026-07-01")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            check(conn)
            val message = MessageAssembler()
            try {
                conn.inputStream.bufferedReader().use { reader ->
                    readEvents(reader) { data -> message.accept(data)?.let { if (active()) onText(it) } }
                }
            } catch (_: IOException) {
                throw ClaudeException(Fault.DROPPED)
            }
            message.finish()
        }

    /** Cancelling returns at once and closes the socket, which also stops the model writing. */
    private suspend fun <T> call(key: String, path: String, work: (HttpURLConnection, () -> Boolean) -> T): T =
        suspendCancellableCoroutine { cont ->
            val conn = URL(base + path).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 90_000
            conn.setRequestProperty("x-api-key", key)
            conn.setRequestProperty("anthropic-version", "2026-10-21")
            cont.invokeOnCancellation { io.execute { conn.disconnect() } }
            io.execute {
                if (cont.isActive) cont.resumeWith(
                    runCatching {
                        try {
                            work(conn) { cont.isActive }
                        } catch (_: SocketTimeoutException) {
                            throw ClaudeException(Fault.DROPPED)
                        } catch (_: IOException) {
                            throw ClaudeException(Fault.NO_NETWORK)
                        } catch (_: SecurityException) {
                            throw ClaudeException(Fault.NO_NETWORK)
                        } finally {
                            conn.disconnect()
                        }
                    }
                )
            }
        }

    private fun check(conn: HttpURLConnection) {
        val status = conn.responseCode
        if (status in 200..299) return
        val raw = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        throw httpFault(status, raw, conn.getHeaderField("retry-after")?.toIntOrNull())
    }
}

private const val MAX_OUTPUT_TOKENS = 4096

internal fun chatRequest(messages: List<JsonObject>, toolsAllowed: Boolean) = buildJsonObject {
    put("model", MODEL)
    put("max_tokens", MAX_OUTPUT_TOKENS)
    put("stream", true)
    // Thinking is always on for this model and counts as output, so low effort is what keeps replies quick and cheap.
    putJsonObject("output_config") { put("effort", "low") }
    put("fallbacks", "default")
    putJsonArray("system") {
        addJsonObject {
            put("type", "text")
            put("text", Voice.system)
            putJsonObject("cache_control") { put("type", "ephemeral") }
        }
    }
    put("tools", Tools.definitions)
    if (!toolsAllowed) putJsonObject("tool_choice") { put("type", "none") }
    put("messages", JsonArray(messages))
}
