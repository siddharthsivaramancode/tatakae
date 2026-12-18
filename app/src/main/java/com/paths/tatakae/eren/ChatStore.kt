package com.paths.tatakae.eren

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*

enum class Speaker { YOU, EREN, ACTION, NOTICE }

@Serializable
data class ChatMessage(
    val id: Long,
    val by: Speaker,
    val text: String,
    val offline: Boolean = false,
    /** False for messages Claude should not see again, such as offline lines and declined requests. */
    val keep: Boolean = true,
)

/** The conversation on disk, apart from AppState so a long chat never slows the rest of the app. */
class ChatStore(context: Context) {
    private val prefs = context.getSharedPreferences("eren_chat", Context.MODE_PRIVATE)

    fun load(): List<ChatMessage> = decode(prefs.getString(KEY, null))
    fun save(messages: List<ChatMessage>) = prefs.edit { putString(KEY, encode(messages)) }
    fun clear() = prefs.edit { clear() }

    companion object {
        const val MAX_SAVED = 120
        private const val MAX_SENT = 12
        private const val MAX_CHARS = 2000
        private const val KEY = "messages"
        private val json = Json { ignoreUnknownKeys = true }
        private val type = ListSerializer(ChatMessage.serializer())

        fun encode(messages: List<ChatMessage>) = json.encodeToString(type, messages.takeLast(MAX_SAVED))
        fun decode(raw: String?): List<ChatMessage> =
            raw?.let { runCatching { json.decodeFromString(type, it) }.getOrNull() }.orEmpty()

        /**
         * Recent turns as text, ending with the newest user message and the live snapshot.
         * Past thinking is left out because it is only valid beside the exact snapshot it was written for.
         */
        fun history(messages: List<ChatMessage>, snapshot: String): List<JsonObject> {
            val recent = messages.filter { it.keep && it.text.isNotBlank() && (it.by == Speaker.YOU || it.by == Speaker.EREN) }
                .takeLast(MAX_SENT).dropWhile { it.by != Speaker.YOU }
            val turns = mutableListOf<Pair<String, MutableList<String>>>()
            recent.forEach { m ->
                val role = if (m.by == Speaker.YOU) "user" else "assistant"
                if (turns.lastOrNull()?.first != role) turns += role to mutableListOf()
                turns.last().second += m.text.take(MAX_CHARS)
            }
            return turns.mapIndexed { i, (role, texts) ->
                buildJsonObject {
                    put("role", role)
                    putJsonArray("content") {
                        if (i == turns.lastIndex && role == "user") add(textBlock(snapshot))
                        texts.forEach { add(textBlock(it)) }
                    }
                }
            }
        }

        fun textBlock(text: String) = buildJsonObject { put("type", "text"); put("text", text) }
    }
}
