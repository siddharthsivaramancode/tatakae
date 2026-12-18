package com.paths.tatakae.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import java.time.LocalDate
import java.time.ZoneId

/** Foreground time since midnight, built from raw events. Daily aggregates do not line up with local midnight. */
object Usage {
    private const val LOOKBACK = 6 * 3_600_000L

    fun today(context: Context): Map<String, Long> {
        val manager = context.getSystemService(UsageStatsManager::class.java)
        val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val events = manager.queryEvents(midnight - LOOKBACK, now) ?: return emptyMap()
        val tally = UsageTally(midnight)
        val e = UsageEvents.Event()
        while (events.getNextEvent(e)) {
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> tally.open(e.packageName, e.className.orEmpty(), e.timeStamp)
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED -> tally.close(e.packageName, e.className.orEmpty(), e.timeStamp)
                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                UsageEvents.Event.DEVICE_SHUTDOWN -> tally.closeAll(e.timeStamp)
            }
        }
        tally.closeAll(now)
        return tally.totals
    }
}

class UsageTally(private val from: Long) {
    private class Open(val since: Long, val screens: MutableSet<String>)

    private val open = HashMap<String, Open>()
    val totals = HashMap<String, Long>()

    fun open(pkg: String, screen: String, at: Long) {
        open.getOrPut(pkg) { Open(at, mutableSetOf()) }.screens += screen
    }

    fun close(pkg: String, screen: String, at: Long) {
        val o = open[pkg] ?: return
        if (o.screens.remove(screen) && o.screens.isEmpty()) finish(pkg, at)
    }

    fun closeAll(at: Long) = open.keys.toList().forEach { finish(it, at) }

    private fun finish(pkg: String, at: Long) {
        val o = open.remove(pkg) ?: return
        val span = at - maxOf(o.since, from)
        if (span > 0) totals.merge(pkg, span, Long::plus)
    }
}
