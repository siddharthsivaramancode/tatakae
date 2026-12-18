package com.paths.tatakae.eren

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import com.paths.tatakae.data.Rules
import com.paths.tatakae.data.Store
import com.paths.tatakae.service.Alarms
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.*

data class ChatUi(
    val messages: List<ChatMessage> = emptyList(),
    /** Text of the reply being written, or null when Eren is not answering. */
    val draft: String? = null,
    val keyTail: String? = null,
    val loaded: Boolean = false,
    /** True when the last message failed and can be sent again. */
    val failed: Boolean = false,
    val turn: Int = 0,
) {
    val busy get() = draft != null

    /** Why Eren is offline, or null when Claude answered last or has not been tried yet. */
    val offline: String?
        get() = when {
            keyTail == null -> "Offline. Fixed replies only"
            messages.lastOrNull { it.by == Speaker.EREN }?.offline == true -> "Offline. Claude was not reached"
            else -> null
        }
}

/** Runs the conversation. Lives for the whole process, so changing tabs does not cut a reply short. Call from the main thread. */
@SuppressLint("StaticFieldLeak") // Holds the application context only.
object ErenChat {
    private const val MAX_ROUNDS = 5

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val flow = MutableStateFlow(ChatUi())
    val ui: StateFlow<ChatUi> = flow.asStateFlow()
    private val client = ClaudeClient()
    private lateinit var app: Context
    private lateinit var store: ChatStore
    private lateinit var vault: KeyVault
    private var job: Job? = null

    fun open(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        store = ChatStore(app)
        vault = KeyVault(app)
        scope.launch {
            val (saved, key) = withContext(Dispatchers.IO) { store.load() to vault.read() }
            flow.update { it.copy(messages = saved, keyTail = key?.takeLast(4), loaded = true) }
        }
    }

    fun send(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || flow.value.busy || !flow.value.loaded) return
        say(Speaker.YOU, clean)
        // Done here, not by Claude, so it works at once and without a network.
        val paused = Store.state.value.paused
        if (paused && Voice.wantsResume(clean)) {
            Store.update(Rules::resume)
            return say(Speaker.ACTION, "Everything is running again")
        }
        if (!paused && Voice.wantsPause(clean)) {
            Store.update(Rules::pause)
            say(Speaker.ACTION, Tools.PAUSED_LINE)
        }
        answer(clean)
    }

    fun retry() {
        val last = flow.value.messages.lastOrNull { it.by == Speaker.YOU } ?: return
        if (!flow.value.busy) answer(last.text)
    }

    fun stop() {
        if (!flow.value.busy) return
        job?.cancel()
        commitDraft()
        flow.update { it.copy(draft = null) }
    }

    fun clear() {
        stop()
        store.clear()
        flow.update { it.copy(messages = emptyList(), failed = false) }
    }

    /** Checks the key with Anthropic, then stores it. Returns what went wrong, or null. */
    suspend fun connect(key: String): String? {
        KeyVault.problem(key)?.let { return it }
        try {
            client.verify(key)
        } catch (e: ClaudeException) {
            return if (e.fault == Fault.NO_NETWORK) "No network. The key was not checked or saved." else explain(e)
        }
        val saved = withContext(Dispatchers.IO) { runCatching { vault.save(key) }.isSuccess }
        if (!saved) return "This phone could not encrypt the key, so it was not saved."
        flow.update { it.copy(keyTail = key.takeLast(4), failed = false) }
        return null
    }

    fun disconnect() {
        stop()
        vault.clear()
        flow.update { it.copy(keyTail = null, failed = false) }
    }

    private fun answer(text: String) {
        val turn = flow.value.turn + 1
        flow.update { it.copy(draft = "", failed = false, turn = turn) }
        job = scope.launch {
            try {
                val key = withContext(Dispatchers.IO) { vault.read() }
                if (key == null) {
                    flow.update { it.copy(keyTail = null) }
                    sayOffline(text)
                } else {
                    converse(key, turn)
                }
            } catch (e: ClaudeException) {
                fail(e, text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The type only. Messages from the network layer can quote headers.
                Log.e("Eren", "Reply failed: ${e.javaClass.simpleName}")
                fail(ClaudeException(Fault.DROPPED), text)
            }
            flow.update { it.copy(draft = null) }
        }
    }

    private suspend fun converse(key: String, turn: Int) {
        val messages = ChatStore.history(flow.value.messages, Snapshot.of(Store.refresh(), System.currentTimeMillis())).toMutableList()
        var acted = false
        for (round in 1..MAX_ROUNDS) {
            val reply = client.send(key, chatRequest(messages, toolsAllowed = round < MAX_ROUNDS)) { piece ->
                flow.update { if (it.turn == turn && it.draft != null) it.copy(draft = it.draft + piece) else it }
            }
            if (reply.stop == "refusal") return refused()
            commitDraft()
            when (reply.stop) {
                "tool_use" -> Unit
                "max_tokens", "model_context_window_exceeded" ->
                    return say(Speaker.NOTICE, "The reply hit the length limit and was cut off.")
                else -> {
                    if (reply.text.isBlank() && !acted) say(Speaker.NOTICE, "No reply came back. Ask again.")
                    return
                }
            }
            if (reply.calls.isEmpty()) return
            messages += message("assistant", reply.usable)
            messages += message("user", reply.calls.map { call ->
                val (text, failed) = act(call, reply.broken)
                if (!failed) acted = true
                buildJsonObject {
                    put("type", "tool_result")
                    put("tool_use_id", call.str("id").orEmpty())
                    put("content", text)
                    if (failed) put("is_error", true)
                }
            })
        }
    }

    /** Returns the text for Claude and whether the call failed. */
    private fun act(call: JsonObject, broken: Map<String, String>): Pair<String, Boolean> {
        broken[call.str("id")]?.let { raw -> return buildJsonObject { put("INVALID_JSON", raw.take(500)) }.toString() to true }
        val name = call.str("name").orEmpty()
        val input = call.obj("input") ?: JsonObject(emptyMap())
        var result: ToolResult? = null
        Store.update { s -> Tools.run(s, name, input, System.currentTimeMillis()).also { result = it }.state }
        val done = checkNotNull(result)
        if (name == "start_focus" && !done.failed) Alarms.scheduleFocus(app)
        done.line?.let { say(Speaker.ACTION, it) }
        return done.reply to done.failed
    }

    /** Drops the partial reply and keeps the declined message out of later requests, where it would be declined again. */
    private fun refused() {
        val asked = flow.value.messages.lastOrNull { it.by == Speaker.YOU }
        flow.update { ui -> ui.copy(draft = "", messages = ui.messages.map { if (it.id == asked?.id) it.copy(keep = false) else it }) }
        if (asked != null && Voice.wantsPause(asked.text)) sayOffline(asked.text)
        else say(Speaker.NOTICE, "Claude declined that message. Put it another way.")
    }

    private fun fail(e: ClaudeException, text: String) {
        commitDraft()
        if (e.fault != Fault.NO_NETWORK) say(Speaker.NOTICE, explain(e))
        if (e.fault == Fault.NO_NETWORK || Voice.wantsPause(text)) sayOffline(text)
        flow.update { it.copy(failed = true) }
    }

    private fun explain(e: ClaudeException) = when (e.fault) {
        Fault.BAD_KEY -> "Anthropic rejected the API key. Connect a working one."
        Fault.BILLING -> "The Anthropic account is out of credit or at its spend limit. Check billing at console.anthropic.com."
        Fault.NO_ACCESS -> "This key is not allowed to use $MODEL."
        Fault.RATE_LIMIT -> "Too many requests on this key. Wait a minute."
        Fault.OVERLOADED -> "Claude is overloaded right now. Try again shortly."
        Fault.NO_NETWORK -> "No network."
        Fault.DROPPED -> "The connection dropped before the reply finished."
        Fault.REJECTED -> "Anthropic rejected the request. ${e.message.orEmpty()}".trim()
    }

    private fun sayOffline(text: String) =
        say(Speaker.EREN, OfflineEren.reply(text, Store.refresh(), System.currentTimeMillis()), offline = true)

    private fun commitDraft() {
        val text = flow.value.draft?.trim().orEmpty()
        flow.update { if (it.draft == null) it else it.copy(draft = "") }
        if (text.isNotEmpty()) say(Speaker.EREN, text)
    }

    private fun say(by: Speaker, text: String, offline: Boolean = false) {
        flow.update { ui ->
            val id = (ui.messages.lastOrNull()?.id ?: 0) + 1
            ui.copy(messages = (ui.messages + ChatMessage(id, by, text, offline, keep = !offline)).takeLast(ChatStore.MAX_SAVED))
        }
        store.save(flow.value.messages)
    }

    private fun message(role: String, content: List<JsonObject>) = buildJsonObject { put("role", role); put("content", JsonArray(content)) }
}
