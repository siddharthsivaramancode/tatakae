package com.paths.tatakae.eren

import com.paths.tatakae.data.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** The app's state as compact text for Claude. Every list is capped so one message cannot grow without limit. */
object Snapshot {
    const val OPEN = "<app_data>"
    const val CLOSE = "</app_data>"
    private val stamp = DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm", Locale.ENGLISH)

    /** One line, capped, and without angle brackets, so no title can close the data block early. */
    fun clean(text: String, max: Int = 120): String =
        text.replace(Regex("[\\p{Cntrl}\\s]+"), " ").replace('<', '(').replace('>', ')').trim()
            .let { if (it.length > max) it.take(max - 3).trimEnd() + "..." else it }

    fun of(state: AppState, now: Long, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        val at = Instant.ofEpochMilli(now).atZone(zone)
        val local = at.toLocalDateTime()
        fun line(text: String) { append(text).append('\n') }
        fun <T> section(title: String, items: List<T>, max: Int, row: (T) -> String) {
            if (items.isEmpty()) return line("$title: none")
            line("$title:")
            items.take(max).forEach { line("- ${row(it)}") }
            if (items.size > max) line("- and ${items.size - max} more not shown")
        }
        fun title(id: String) = state.goals.firstOrNull { it.id == id }?.let { ", goal \"${clean(it.title, 60)}\"" }.orEmpty()
        fun task(t: Task) = buildString {
            append(if (t.done) "[done] " else "[open] ")
            t.start?.let { append(clock(it)).append(' ') }
            append("${t.minutes}m \"${clean(t.title)}\" (id ${clean(t.id)}")
            t.goalId?.let { append(title(it)) }
            if (!t.done && t.day < state.day) append(", carried over from ${t.day}")
            if (t.day > state.day) append(", on ${t.day}")
            append(')')
        }
        fun habit(h: Habit) = "${if (h.id in state.doneIds) "[done]" else "[open]"} \"${clean(h.title)}\" (id ${clean(h.id)}" +
            "${h.reminder?.let { ", reminder ${clock(it)}" }.orEmpty()})"

        line(OPEN)
        line("now: ${at.format(stamp)}")
        if (state.paused) line("PAUSED: the user feels really bad and everything is stopped until they resume")
        line("strict mode: ${if (state.strict) "on until midnight" else "off"}")
        line("tiktok feed: ${feed(state, now)}. Sessions used ${state.sessionsUsed} of $SESSIONS_PER_DAY")
        line("streak: ${days(state.streak)} with at least one habit kept")
        line("focus timer: " + when {
            state.focus.running -> "running, ${minutes(state.focus.left(now))} min left"
            state.focus.idle -> "idle"
            else -> "paused with ${minutes(state.focus.left(now))} min left"
        })
        val due = state.dueToday
        section("habits due today, ${due.count { it.id in state.doneIds }} of ${due.size} done", due, 25, ::habit)
        (state.habits - due.toSet()).takeIf { it.isNotEmpty() }?.let { rest ->
            section("habits not due today", rest, 10) { h ->
                "${habit(h)} on ${h.days.sorted().joinToString(" ") { java.time.DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }}"
            }
        }
        val past = (1L..7L).map { state.date.minusDays(it) }.mapNotNull { d -> state.history[d.toString()]?.let { d to it } }
        if (past.isNotEmpty()) line("habits kept on recent days: " + past.joinToString { (d, r) -> "$d ${r.done.size}/${r.due}" })
        section("tasks today", state.tasksToday, 30, ::task)
        val later = state.tasks.filter { !it.done && it.day > state.day }.sortedWith(compareBy({ it.day }, { it.start ?: 1440 }))
        if (later.isNotEmpty()) section("upcoming tasks", later, 12, ::task)
        section("goals", state.goals, 12) { g ->
            "\"${clean(g.title)}\" (id ${clean(g.id)})${if (g.why.isBlank()) "" else ", why: ${clean(g.why, 200)}"}"
        }
        val screen = (0L..6L).map { state.date.minusDays(it) }.mapNotNull { d -> state.screen[d.toString()]?.let { d to it } }
        section("screen time", screen, 7) { (d, s) ->
            val top = s.apps.entries.sortedByDescending { it.value }.take(3).joinToString { "${clean(it.key, 50)} ${it.value}m" }
            "${day(d, state.date)}: ${s.total}m total, TikTok ${s.tiktok}m, shield shown ${s.shields} times${if (top.isEmpty()) "" else ", top: $top"}"
        }
        if (state.limits.isNotEmpty()) section("app limits per day", state.limits.entries.sortedBy { it.key }, 10) { "${clean(it.key, 50)} ${it.value}m" }
        if (state.quiet.isNotEmpty()) section("quiet windows", state.quiet, 6) { w ->
            "\"${clean(w.title, 60)}\" ${clock(w.start)} to ${clock(w.end)}${if (w.contains(local)) ", active now" else ""}"
        }
        if (state.syncContext.isNotBlank()) line("synced notes from the user's computer: \"${clean(state.syncContext, 1500)}\"")
        append(CLOSE)
    }

    private fun feed(s: AppState, now: Long) = when (s.feedStatus(now)) {
        FeedStatus.ACTIVE -> "open, ${minutes(s.sessionLeft(now))} min left in this session"
        FeedStatus.READY -> "one session earned and not started"
        FeedStatus.SPENT -> "locked until midnight, both sessions spent"
        FeedStatus.NEEDS_HABIT -> "locked, ${s.sessionsUsed + 1 - s.doneCount} more to complete from the habits to earn the next session"
    }

    private fun day(d: LocalDate, today: LocalDate) = if (d == today) "$d (today so far)" else "$d"
}

internal fun clock(minute: Int) = "%02d:%02d".format(Locale.ROOT, minute / 60, minute % 60)
internal fun minutes(ms: Long) = (ms + 59_999) / 60_000
internal fun days(n: Int) = if (n == 1) "1 day" else "$n days"
