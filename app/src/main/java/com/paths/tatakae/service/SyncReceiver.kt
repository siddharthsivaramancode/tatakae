package com.paths.tatakae.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.paths.tatakae.data.Rules
import com.paths.tatakae.data.Store
import com.paths.tatakae.data.SyncGoal
import com.paths.tatakae.data.SyncPlan
import com.paths.tatakae.data.SyncTask
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.IOException

/** Reads the plan file from the PC. One bad item is dropped without losing the rest. */
object SyncParser {
    const val MAX_BYTES = 64 * 1024
    const val MAX_GOALS = 5
    const val MAX_TASKS = 8
    private const val MAX_ID = 64
    private const val MAX_TITLE = 80
    private const val MAX_WHY = 160
    private const val MAX_CONTEXT = 600
    private const val CLOCK_SLACK_MS = 24 * 60 * 60_000L

    /** Null when the text is not a usable plan. */
    fun parse(text: String, now: Long): SyncPlan? {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        // A plan from the far future would block every later sync, because only newer plans are applied.
        val generatedAt = (root["generatedAt"] as? JsonPrimitive)?.longOrNull
            ?.takeIf { it in 1..now + CLOCK_SLACK_MS } ?: return null
        return SyncPlan(
            generatedAt = generatedAt,
            goals = root.items("goals").mapNotNull { o ->
                SyncGoal(o.id() ?: return@mapNotNull null, o.title() ?: return@mapNotNull null, o.line("why", MAX_WHY).orEmpty())
            }.distinctBy { it.id }.take(MAX_GOALS),
            tasks = root.items("tasks").mapNotNull { o ->
                SyncTask(
                    o.id() ?: return@mapNotNull null,
                    o.title() ?: return@mapNotNull null,
                    o.line("goalId", MAX_ID),
                    (o["minutes"] as? JsonPrimitive)?.doubleOrNull?.toInt()?.coerceIn(10, 120) ?: 30,
                )
            }.distinctBy { it.id }.take(MAX_TASKS),
            context = root.line("context", MAX_CONTEXT).orEmpty(),
        )
    }

    private fun JsonObject.items(key: String) = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun JsonObject.id() = text(this["id"])?.takeIf { it.length <= MAX_ID }
    private fun JsonObject.title() = line("title", MAX_TITLE)
    private fun JsonObject.line(key: String, max: Int) = text(this[key])?.take(max)?.trim()

    private fun text(e: JsonElement?) = (e as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        ?.replace(Regex("[\\s\\p{Cntrl}]+"), " ")?.trim()?.ifEmpty { null }
}

/** Imports files/sync.json. The file stays in place, and a plan that was already applied changes nothing. */
object SyncImport {
    private const val TAG = "Sync"

    enum class Result(val code: Int) { NOTHING(0), IMPORTED(1), REFUSED(2), PAUSED(3) }

    /** While paused the plan waits on disk and is read when the user resumes. */
    fun run(context: Context): Result {
        if (Store.state.value.paused) return Result.PAUSED
        val file = File(context.filesDir, "sync.json")
        if (!file.isFile) return Result.NOTHING
        val text = try {
            read(file)
        } catch (e: IOException) {
            Log.w(TAG, "Plan unreadable: ${e.javaClass.simpleName}")
            return Result.REFUSED
        }
        val plan = text?.let { SyncParser.parse(it, System.currentTimeMillis()) }
        if (plan == null) {
            Log.w(TAG, "Plan refused: too large or not valid")
            return Result.REFUSED
        }
        var fresh = false
        Store.update { s ->
            fresh = plan.generatedAt > (s.syncedAt ?: 0)
            Rules.applySync(s, plan)
        }
        if (fresh) Log.i(TAG, "Plan imported: ${plan.goals.size} goals, ${plan.tasks.size} tasks")
        return Result.IMPORTED
    }

    /** Null when the file is over the size cap. */
    internal fun read(file: File): String? =
        if (file.length() > SyncParser.MAX_BYTES) null else file.readText()
}

/** Picks up a plan that arrived while the app could not answer the broadcast. Call after Store.init. */
fun importPending(context: Context) {
    SyncImport.run(context)
}

/** Told by the PC over adb that a new plan is in place. The manifest limits senders to holders of DUMP. */
class SyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val result = SyncImport.run(context)
        // push.py reads this code to tell an import from a refusal.
        if (isOrderedBroadcast) resultCode = result.code
    }

    companion object {
        const val ACTION = "com.paths.tatakae.SYNC"
    }
}
