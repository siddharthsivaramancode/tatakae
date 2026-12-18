package com.paths.tatakae.eren

import kotlinx.serialization.json.*
import java.io.BufferedReader

/** Calls [onData] with the payload of each server-sent event. */
fun readEvents(reader: BufferedReader, onData: (String) -> Unit) {
    val data = StringBuilder()
    fun flush() {
        if (data.isNotEmpty()) onData(data.toString())
        data.clear()
    }
    while (true) {
        val line = reader.readLine() ?: return flush()
        when {
            line.isEmpty() -> flush()
            line.startsWith("data:") -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.removePrefix("data:").removePrefix(" "))
            }
        }
    }
}

/** Rebuilds a message from its stream events. Unknown events, blocks and deltas are tolerated, as the API may add more. */
class MessageAssembler {
    private class Block(val start: JsonObject) {
        val text = StringBuilder()
        val input = StringBuilder()
        val thinking = StringBuilder()
        val signature = StringBuilder()
    }

    private val blocks = sortedMapOf<Int, Block>()
    private var stop: String? = null
    private var ended = false

    /** Returns visible text if this event carried any. */
    fun accept(data: String): String? {
        val event = runCatching { Json.parseToJsonElement(data) as JsonObject }.getOrElse { throw ClaudeException(Fault.DROPPED) }
        val index = (event["index"] as? JsonPrimitive)?.intOrNull ?: 0
        when (event.type) {
            "content_block_start" -> {
                val block = Block(event.obj("content_block") ?: return null)
                blocks[index] = block
                block.text.append(block.start.str("text").orEmpty())
                return block.text.toString().ifEmpty { null }
            }
            "content_block_delta" -> {
                val delta = event.obj("delta") ?: return null
                val block = blocks[index] ?: return null
                when (delta.type) {
                    "text_delta" -> return delta.str("text")?.also { block.text.append(it) }
                    "input_json_delta" -> block.input.append(delta.str("partial_json").orEmpty())
                    "thinking_delta" -> block.thinking.append(delta.str("thinking").orEmpty())
                    "signature_delta" -> block.signature.append(delta.str("signature").orEmpty())
                }
            }
            "message_delta" -> event.obj("delta")?.str("stop_reason")?.let { stop = it }
            "message_stop" -> ended = true
            "error" -> throw apiFault(event.obj("error"), null)
        }
        return null
    }

    fun finish(): Reply {
        val reason = stop
        if (!ended || reason == null) throw ClaudeException(Fault.DROPPED)
        val broken = mutableMapOf<String, String>()
        val content = blocks.values.mapNotNull { b ->
            when (b.start.type) {
                // The API refuses empty text blocks when they are sent back.
                "text" -> if (b.text.isEmpty()) null else b.start.with("text", b.text.toString())
                "thinking" -> b.start.with("thinking", b.start.str("thinking").orEmpty() + b.thinking)
                    .let { if (b.signature.isEmpty()) it else it.with("signature", b.signature.toString()) }
                "tool_use" -> {
                    val raw = b.input.toString()
                    val input = if (raw.isBlank()) b.start.obj("input") ?: JsonObject(emptyMap())
                    else runCatching { Json.parseToJsonElement(raw) as JsonObject }.getOrElse {
                        broken[b.start.str("id").orEmpty()] = raw
                        buildJsonObject { put("INVALID_JSON", raw) }
                    }
                    JsonObject(b.start + ("input" to input))
                }
                else -> b.start
            }
        }
        return Reply(content, reason, broken)
    }

    private fun JsonObject.with(key: String, value: String) = JsonObject(this + (key to JsonPrimitive(value)))
}

internal fun httpFault(status: Int, body: String, retryAfter: Int?): ClaudeException {
    val error = runCatching { (Json.parseToJsonElement(body) as JsonObject).obj("error") }.getOrNull()
    return apiFault(error, status, retryAfter)
}

private fun apiFault(error: JsonObject?, status: Int?, retryAfter: Int? = null): ClaudeException {
    val type = error?.type
    val fault = when {
        status == 401 || type == "authentication_error" -> Fault.BAD_KEY
        status == 402 || type == "billing_error" || error?.obj("details")?.str("error_code") == "enforced_spend_limit_reached" -> Fault.BILLING
        status == 403 || status == 404 || type == "permission_error" || type == "not_found_error" -> Fault.NO_ACCESS
        status == 429 || type == "rate_limit_error" -> Fault.RATE_LIMIT
        status != null && status >= 500 || type in setOf("overloaded_error", "api_error", "timeout_error") -> Fault.OVERLOADED
        else -> Fault.REJECTED
    }
    return ClaudeException(fault, error?.str("message").orEmpty().take(200), retryAfter, early = status != null)
}
