package com.paths.tatakae.eren

import com.paths.tatakae.data.*
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** One line for the home screen. */
fun erenLine(state: AppState, now: Long): String = OfflineEren.line(state, now)

/** Fixed replies chosen from real state. Used without a key or a network. Never changes anything. */
object OfflineEren {
    fun line(s: AppState, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val at = local(now, zone)
        val open = s.dueToday.filter { it.id !in s.doneIds }
        val next = s.nextTask
        val start = next?.start
        val until = start?.minus(at.hour * 60 + at.minute)
        val tiktok = s.screen[s.day]?.tiktok ?: 0
        return when {
            s.paused -> "Everything is paused. Rest. I am here."
            s.focus.running -> "Stay in the block. Nothing else exists until it ends."
            s.sessionLeft(now) > 0 -> "The feed is open. You paid for it. Know when to leave."
            at.hour >= 23 || at.hour < 5 -> "It is late. Sleep. You need it for tomorrow."
            next != null && next.day == s.day && until != null && until in 0..60 ->
                "${title(next)} at ${clock(start)}. Be ready."
            s.dueToday.isNotEmpty() && open.isEmpty() && next == null -> "Everything you set out to do is done. Rest."
            s.dueToday.isNotEmpty() && open.isEmpty() -> "Habits are kept. ${title(next!!)} is still open."
            at.hour >= 18 && s.doneCount == 0 && s.streak > 0 -> "${days(s.streak)} behind you. One habit keeps it alive."
            s.feedStatus(now) == FeedStatus.SPENT -> "Both sessions are gone. The rest of the day is yours."
            tiktok >= 60 -> "$tiktok minutes went to TikTok today. Decide where the next hour goes."
            s.doneCount == 0 && open.isNotEmpty() -> pick(
                s, "Nothing is done yet. Start with ${habit(open.first())}.",
                "The day is open. ${habit(open.first())} first.",
                "You know what comes first. ${habit(open.first())}.",
            )
            next != null -> "${title(next)} is next. Begin."
            open.isNotEmpty() -> "${open.size} ${if (open.size == 1) "habit" else "habits"} left. ${habit(open.first())} is next."
            s.habits.isEmpty() -> "There is nothing to fight for here yet. Set one habit."
            else -> pick(s, "Keep moving.", "The day is clear. Choose what matters.", "Nobody will do this for you. Keep going.")
        }
    }

    fun reply(text: String, s: AppState, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (Voice.isDistress(text)) return Voice.DISTRESS
        if (Voice.wantsPause(text)) return Voice.EASE
        if (s.paused) return "Everything is still paused. I can only use fixed lines right now, but you can keep writing, or rest. Resume when you are ready."
        val q = text.lowercase()
        fun asks(vararg words: String) = words.any { Regex("\\b$it").containsMatchIn(q) }
        return when {
            asks("screen", "phone", "hours", "how long") -> screen(s)
            asks("feed", "tiktok", "unlock", "session") -> feed(s, now)
            asks("strict", "limit", "block") -> strict(s)
            asks("review", "today go", "how did", "progress") -> review(s)
            asks("plan", "schedule", "organi") -> plan(s, now, zone)
            asks("next", "what now", "what should", "start") -> next(s)
            asks("streak", "habit") -> habits(s)
            asks("goal", "why") -> goals(s)
            asks("task", "todo", "to do") -> plan(s, now, zone)
            else -> "I can only read your data right now, not talk it through. ${line(s, now, zone)}"
        }
    }

    private fun plan(s: AppState, now: Long, zone: ZoneId): String {
        val at = local(now, zone)
        val habits = s.dueToday.filter { it.id !in s.doneIds }
        val tasks = s.tasksToday.filter { !it.done }
        if (habits.isEmpty() && tasks.isEmpty()) return "Nothing is open today. Add what matters, or rest."
        if (at.hour >= 23 || at.hour < 5) return "It is too late to plan. Sleep. ${habits.size + tasks.size} things are open and they can wait."
        val (timed, loose) = tasks.partition { it.start != null }
        val rows = timed.map { "${clock(it.start!!)} ${title(it)}, ${it.minutes}m" } +
            loose.map { "${title(it)}, ${it.minutes}m" } + habits.map { habit(it) }
        val total = tasks.sumOf { it.minutes }
        return buildString {
            append("What is open, in order:\n")
            rows.take(MAX_ROWS).forEach { append("- $it\n") }
            if (rows.size > MAX_ROWS) append("- and ${rows.size - MAX_ROWS} more\n")
            append(
                when {
                    total > (23 - at.hour) * 60 -> "Tasks alone are $total minutes. That does not fit in what is left. Move something."
                    total > 0 -> "Tasks come to $total minutes. Leave room to eat. Begin with the first."
                    else -> "Begin with the first."
                }
            )
        }
    }

    private fun next(s: AppState): String {
        s.nextTask?.let { t ->
            return "${title(t)}. ${t.minutes} minutes${t.start?.let { " at ${clock(it)}" }.orEmpty()}. Only that."
        }
        val open = s.dueToday.firstOrNull { it.id !in s.doneIds } ?: return "Nothing is waiting. Rest, or choose something worth doing."
        return "${habit(open)}. Do that, then look again."
    }

    private fun feed(s: AppState, now: Long) = when (s.feedStatus(now)) {
        FeedStatus.ACTIVE -> "It is open for ${minutes(s.sessionLeft(now))} more minutes. Then it closes."
        FeedStatus.READY -> "You have earned a session. Start it from Home, if you still want it."
        FeedStatus.SPENT -> "Both sessions are spent. It opens again after midnight and one habit."
        FeedStatus.NEEDS_HABIT -> (s.sessionsUsed + 1 - s.doneCount).let { n ->
            "Locked. Complete $n ${if (n == 1) "habit" else "habits"} and it opens for 30 minutes." +
                s.dueToday.firstOrNull { it.id !in s.doneIds }?.let { " ${habit(it)} is open." }.orEmpty()
        }
    }

    private fun screen(s: AppState): String {
        val today = s.screen[s.day] ?: return "I have no screen time for today. Check that Usage Access is on."
        val before = (1L..7L).mapNotNull { s.screen[s.date.minusDays(it).toString()]?.total }
        return "${hours(today.total)} on the phone today. ${today.tiktok} minutes of it on TikTok." +
            if (before.isEmpty()) "" else " Your recent average for a full day is ${hours(before.average().toInt())}."
    }

    private fun strict(s: AppState) =
        if (s.strict) "Strict Mode is on until midnight. You chose that. It holds."
        else "Strict Mode is off. ${if (s.limits.isEmpty()) "No app limits are set." else "App limits set: ${s.limits.size}."} Both are yours to set."

    private fun habits(s: AppState): String {
        val open = s.dueToday.filter { it.id !in s.doneIds }
        return "Streak: ${days(s.streak)}. " +
            if (s.dueToday.isEmpty()) "No habits are due today."
            else if (open.isEmpty()) "All of today's habits are kept."
            else "Still open today: ${open.joinToString { habit(it) }}."
    }

    private fun goals(s: AppState): String {
        val g = s.goals.firstOrNull() ?: return "You have not written down a goal. Decide what you want first."
        return "${Snapshot.clean(g.title)}." + (if (g.why.isBlank()) "" else " You wrote why: ${Snapshot.clean(g.why, 200)}") +
            if (s.goals.size > 1) "\nOthers on your list: ${s.goals.size - 1}." else ""
    }

    private fun review(s: AppState): String {
        val due = s.dueToday
        val tasks = s.tasksToday
        return "Habits: ${due.count { it.id in s.doneIds }} of ${due.size}. Tasks: ${tasks.count { it.done }} of ${tasks.size}. " +
            "TikTok sessions: ${s.sessionsUsed} of $SESSIONS_PER_DAY. " +
            if (s.doneCount == 0 && tasks.none { it.done }) "Nothing is marked yet. One thing changes that."
            else "That part is done. Look at what is left and choose."
    }

    private const val MAX_ROWS = 10
    private fun local(now: Long, zone: ZoneId): LocalDateTime = Instant.ofEpochMilli(now).atZone(zone).toLocalDateTime()
    private fun title(t: Task) = Snapshot.clean(t.title, 80)
    private fun habit(h: Habit) = Snapshot.clean(h.title, 60)
    private fun hours(m: Int) = if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
    private fun pick(s: AppState, vararg lines: String) = lines[Math.floorMod(s.date.toEpochDay(), lines.size)]
}
