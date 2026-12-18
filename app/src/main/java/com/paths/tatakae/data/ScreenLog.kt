package com.paths.tatakae.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import com.paths.tatakae.service.TIKTOK
import com.paths.tatakae.ui.Permissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

data class UseEvent(val kind: Kind, val pkg: String, val screen: String, val at: Long) {
    enum class Kind { OPEN, CLOSE, ALL_CLOSED }
}

/** Copies screen time into [AppState.screen]. Android forgets raw events within days, so each day is saved while it can be read. */
object ScreenLog {
    private const val LOOKBACK = 6 * 3_600_000L
    private const val DAYS_BACK = 9L
    private const val TOP_APPS = 8
    private const val MINUTE = 60_000L

    private val lock = Mutex()
    private var scannedOn: LocalDate? = null

    /** Returns false when Usage Access is off or Android returned no events. Nothing is written in that case. */
    suspend fun refresh(context: Context): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!Permissions.usage(context)) return@withLock false
            val today = LocalDate.now()
            val zone = ZoneId.systemDefault()
            val now = System.currentTimeMillis()
            // Past days only need one read per day. After that only today moves.
            val back = if (scannedOn == today) 0L else DAYS_BACK
            val events = read(context, start(today.minusDays(back), zone) - LOOKBACK, now)
            if (events.isEmpty()) return@withLock false
            val fresh = days(events, today, back, now, zone, hidden(context))
            Store.update { it.copy(screen = merge(it.screen, fresh, today)) }
            scannedOn = today
            true
        }
    }

    private fun read(context: Context, from: Long, to: Long): List<UseEvent> {
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(from, to) ?: return emptyList()
        val out = ArrayList<UseEvent>()
        val e = UsageEvents.Event()
        while (events.getNextEvent(e)) {
            val kind = when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> UseEvent.Kind.OPEN
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> UseEvent.Kind.CLOSE
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> UseEvent.Kind.ALL_CLOSED
                else -> continue
            }
            out += UseEvent(kind, e.packageName.orEmpty(), e.className.orEmpty(), e.timeStamp)
        }
        return out
    }

    /** Settings registers a fallback launcher, but time spent in it is real. */
    private fun hidden(context: Context): Set<String> =
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet() - "com.android.settings" + "com.android.systemui"

    private fun start(day: LocalDate, zone: ZoneId) = day.atStartOfDay(zone).toInstant().toEpochMilli()

    /** A past day is included only if events reach back before it began. A half-forgotten day would read as a good one. */
    fun days(events: List<UseEvent>, today: LocalDate, back: Long, now: Long, zone: ZoneId, hidden: Set<String>): Map<String, ScreenDay> {
        val first = events.minOfOrNull { it.at } ?: return emptyMap()
        return (0..back).map { today.minusDays(it) }
            .filter { it == today || first < start(it, zone) }
            .associate { day ->
                val from = start(day, zone)
                val to = minOf(now, start(day.plusDays(1), zone))
                day.toString() to summarise(tally(events, from, to), hidden)
            }
    }

    private fun tally(events: List<UseEvent>, from: Long, to: Long): Map<String, Long> {
        val tally = UsageTally(from)
        for (e in events) {
            if (e.at < from - LOOKBACK || e.at >= to) continue
            when (e.kind) {
                UseEvent.Kind.OPEN -> tally.open(e.pkg, e.screen, e.at)
                UseEvent.Kind.CLOSE -> tally.close(e.pkg, e.screen, e.at)
                UseEvent.Kind.ALL_CLOSED -> tally.closeAll(e.at)
            }
        }
        tally.closeAll(to)
        return tally.totals
    }

    fun summarise(used: Map<String, Long>, hidden: Set<String>): ScreenDay {
        val shown = used - hidden
        return ScreenDay(
            total = (shown.values.sum() / MINUTE).toInt(),
            tiktok = ((shown[TIKTOK] ?: 0) / MINUTE).toInt(),
            apps = shown.entries.filter { it.value >= MINUTE }.sortedByDescending { it.value }.take(TOP_APPS)
                .associate { it.key to (it.value / MINUTE).toInt() },
        )
    }

    /** A saved past day is only ever replaced by a fuller reading of it. */
    fun merge(old: Map<String, ScreenDay>, fresh: Map<String, ScreenDay>, today: LocalDate): Map<String, ScreenDay> =
        old + fresh.filter { (day, new) ->
            val saved = old[day]
            // An empty day cannot be told apart from a day Android did not log.
            if (day == today.toString()) saved != null || new.total > 0 else new.total > (saved?.total ?: 0)
        }.mapValues { (day, new) -> new.copy(shields = old[day]?.shields ?: 0) }
}
