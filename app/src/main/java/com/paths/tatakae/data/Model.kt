package com.paths.tatakae.data

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

const val SESSIONS_PER_DAY = 2
const val SESSION_MS = 30 * 60_000L
const val FOCUS_HABIT_ID = "deep_work"
val EVERY_DAY = (1..7).toSet()

@Serializable
data class Habit(
    val id: String,
    val title: String,
    val icon: String = "mark",
    /** ISO weekdays, Monday = 1. */
    val days: Set<Int> = EVERY_DAY,
    /** Minute of day, or null for no reminder. */
    val reminder: Int? = null,
)

/** One day of history. [due] is frozen per day so later habit edits never rewrite the past. */
@Serializable
data class DayRecord(val done: Set<String> = emptySet(), val due: Int = 0)

@Serializable
data class QuietWindow(
    val id: String,
    val title: String,
    val start: Int,
    val end: Int,
    val days: Set<Int> = EVERY_DAY,
) {
    /** Windows may cross midnight. The part after midnight belongs to the day the window began. */
    fun contains(at: LocalDateTime): Boolean {
        val minute = at.hour * 60 + at.minute
        val today = at.dayOfWeek.value
        if (start < end) return today in days && minute in start until end
        val yesterday = at.dayOfWeek.minus(1).value
        return (today in days && minute >= start) || (yesterday in days && minute < end)
    }
}

@Serializable
data class FocusTimer(
    val minutes: Int = 25,
    val endsAt: Long? = null,
    val pausedLeft: Long? = null,
) {
    val running get() = endsAt != null
    val idle get() = endsAt == null && pausedLeft == null
    fun left(now: Long): Long = when {
        endsAt != null -> (endsAt - now).coerceIn(0, minutes * 60_000L)
        pausedLeft != null -> pausedLeft
        else -> minutes * 60_000L
    }
}

/** Something worth fighting for. Tasks hang off it. [source] is "you", "eren" or "claude" (the PC sync). */
@Serializable
data class Goal(val id: String, val title: String, val why: String = "", val source: String = "you")

@Serializable
data class Task(
    val id: String,
    val title: String,
    /** ISO date the task is planned for. */
    val day: String,
    val goalId: String? = null,
    /** Minute of day, or null when it has no fixed time. */
    val start: Int? = null,
    val minutes: Int = 30,
    val doneAt: Long? = null,
    val source: String = "you",
    val remind: Boolean = false,
) {
    val done get() = doneAt != null
}

/** One day of measured screen time, in minutes, plus how often a shield came up. */
@Serializable
data class ScreenDay(val total: Int = 0, val tiktok: Int = 0, val apps: Map<String, Int> = emptyMap(), val shields: Int = 0)

/** Short-video surfaces that can be covered while the rest of their app stays open. */
enum class Surface { TIKTOK_FRIENDS, TIKTOK_SEARCH, INSTAGRAM_REELS, YOUTUBE_SHORTS }

/** The file the PC sync writes. Ids are stable between runs, so a repeat updates instead of duplicating. */
@Serializable
data class SyncPlan(
    val generatedAt: Long,
    val goals: List<SyncGoal> = emptyList(),
    val tasks: List<SyncTask> = emptyList(),
    /** Two or three sentences on what the user is working on, for Eren. */
    val context: String = "",
)

@Serializable data class SyncGoal(val id: String, val title: String, val why: String = "")
@Serializable data class SyncTask(val id: String, val title: String, val goalId: String? = null, val minutes: Int = 30)

enum class FeedStatus { ACTIVE, READY, NEEDS_HABIT, SPENT }

@Serializable
data class AppState(
    val day: String = "",
    val habits: List<Habit> = defaultHabits,
    val history: Map<String, DayRecord> = emptyMap(),
    val sessionsUsed: Int = 0,
    val sessionStart: Long? = null,
    /** Package name to daily cap in minutes. */
    val limits: Map<String, Int> = emptyMap(),
    val quiet: List<QuietWindow> = emptyList(),
    val strictDay: String? = null,
    val focus: FocusTimer = FocusTimer(),
    val goals: List<Goal> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val screen: Map<String, ScreenDay> = emptyMap(),
    val surfaces: Set<Surface> = Surface.entries.toSet(),
    /** Synced items the user deleted. They must not come back on the next sync. */
    val dismissed: Set<String> = emptySet(),
    val syncedAt: Long? = null,
    val syncContext: String = "",
    /** Everything is stopped because the user is having a hard time. Only they end it. */
    val paused: Boolean = false,
    /** Days touched by a pause. They never break the streak. */
    val restDays: Set<String> = emptySet(),
) {
    /** Today's plan: timed tasks in order, then the rest. Unfinished tasks from earlier days carry over. */
    val tasksToday get() = tasks.filter { it.day == day || (it.day < day && !it.done) }
        .sortedWith(compareBy({ it.done }, { it.start ?: 1440 }))
    val nextTask get() = tasksToday.firstOrNull { !it.done }

    val strict get() = day.isNotEmpty() && strictDay == day
    val date: LocalDate get() = if (day.isEmpty()) LocalDate.now() else LocalDate.parse(day)
    val dueToday get() = habits.filter { date.dayOfWeek.value in it.days }
    val doneIds get() = history[day]?.done.orEmpty()
    val doneCount get() = habits.count { it.id in doneIds }
    val progress: Float
        get() = dueToday.size.let { n -> if (n == 0) 0f else dueToday.count { it.id in doneIds } / n.toFloat() }
    val sessionsLeft get() = (SESSIONS_PER_DAY - sessionsUsed).coerceAtLeast(0)

    /** The lower bound means setting the clock back ends a session instead of extending it. */
    fun sessionLeft(now: Long): Long {
        val start = sessionStart ?: return 0
        return if (now in start until start + SESSION_MS) start + SESSION_MS - now else 0
    }

    fun feedStatus(now: Long) = when {
        sessionLeft(now) > 0 -> FeedStatus.ACTIVE
        sessionsLeft == 0 -> FeedStatus.SPENT
        doneCount > sessionsUsed -> FeedStatus.READY
        else -> FeedStatus.NEEDS_HABIT
    }

    /** Consecutive days with at least one habit kept. An unfinished today or a paused day does not break it. */
    val streak: Int
        get() {
            fun kept(d: LocalDate) = history[d.toString()]?.done?.isNotEmpty() == true
            var d = if (kept(date)) date else date.minusDays(1)
            var n = 0
            while (kept(d) || d.toString() in restDays) { if (kept(d)) n++; d = d.minusDays(1) }
            return n
        }

    fun ratio(d: LocalDate): Float {
        if (d == date) return progress
        val r = history[d.toString()] ?: return 0f
        return if (r.due == 0) 0f else (r.done.size / r.due.toFloat()).coerceAtMost(1f)
    }

    fun activeQuiet(at: LocalDateTime) = quiet.firstOrNull { it.contains(at) }

    /** Starts a fresh day when the date changes. Any open session ends at midnight. */
    fun rolledTo(today: LocalDate): AppState =
        if (day == today.toString()) this
        else copy(day = today.toString(), sessionsUsed = 0, sessionStart = null, restDays = if (paused) restDays + daysTo(today) else restDays).synced()

    private fun daysTo(today: LocalDate) =
        generateSequence(date) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.map { it.toString() }.toSet()

    /** Keeps today's history row in line with the habits that exist right now. */
    fun synced(): AppState {
        val ids = habits.map { it.id }.toSet()
        val done = doneIds intersect ids
        val due = (dueToday.map { it.id }.toSet() + done).size
        return copy(history = history + (day to DayRecord(done, due)))
    }
}

/** Rule changes. Under Strict Mode anything that loosens a rule returns the state unchanged. */
object Rules {
    fun toggleHabit(s: AppState, id: String): AppState {
        val done = if (id in s.doneIds) s.doneIds - id else s.doneIds + id
        return s.copy(history = s.history + (s.day to DayRecord(done))).synced()
    }

    fun startSession(s: AppState, now: Long): AppState =
        if (s.feedStatus(now) != FeedStatus.READY) s
        else s.copy(sessionsUsed = s.sessionsUsed + 1, sessionStart = now)

    fun saveHabit(s: AppState, h: Habit): AppState {
        if (s.strict) return s
        val exists = s.habits.any { it.id == h.id }
        return s.copy(habits = if (exists) s.habits.map { if (it.id == h.id) h else it } else s.habits + h).synced()
    }

    fun deleteHabit(s: AppState, id: String) =
        if (s.strict) s else s.copy(habits = s.habits.filterNot { it.id == id }).synced()

    fun setLimit(s: AppState, pkg: String, minutes: Int?): AppState {
        val old = s.limits[pkg]
        if (s.strict && old != null && (minutes == null || minutes > old)) return s
        return s.copy(limits = if (minutes == null) s.limits - pkg else s.limits + (pkg to minutes))
    }

    fun saveQuiet(s: AppState, w: QuietWindow): AppState {
        val exists = s.quiet.any { it.id == w.id }
        if (s.strict && exists) return s
        return s.copy(quiet = if (exists) s.quiet.map { if (it.id == w.id) w else it } else s.quiet + w)
    }

    fun deleteQuiet(s: AppState, id: String) =
        if (s.strict) s else s.copy(quiet = s.quiet.filterNot { it.id == id })

    fun saveGoal(s: AppState, g: Goal) =
        s.copy(goals = if (s.goals.any { it.id == g.id }) s.goals.map { if (it.id == g.id) g else it } else s.goals + g)

    fun deleteGoal(s: AppState, id: String) = s.copy(
        goals = s.goals.filterNot { it.id == id },
        tasks = s.tasks.map { if (it.goalId == id) it.copy(goalId = null) else it },
        dismissed = s.dismissed + id,
    )

    fun saveTask(s: AppState, t: Task) =
        s.copy(tasks = if (s.tasks.any { it.id == t.id }) s.tasks.map { if (it.id == t.id) t else it } else s.tasks + t)

    /** A finished task moves to the day it was finished, so history reads correctly. */
    fun toggleTask(s: AppState, id: String, now: Long) = s.copy(tasks = s.tasks.map {
        if (it.id != id) it else if (it.done) it.copy(doneAt = null) else it.copy(doneAt = now, day = s.day)
    })

    fun deleteTask(s: AppState, id: String) = s.copy(tasks = s.tasks.filterNot { it.id == id }, dismissed = s.dismissed + id)

    fun setSurface(s: AppState, surface: Surface, covered: Boolean) =
        if (s.strict && !covered) s else s.copy(surfaces = if (covered) s.surfaces + surface else s.surfaces - surface)

    /** Merges a PC sync. Adds what is new, retires what went stale, and never brings back what the user deleted. */
    fun applySync(s: AppState, plan: SyncPlan): AppState {
        if (plan.generatedAt <= (s.syncedAt ?: 0)) return s
        val goals = plan.goals.filter { it.id !in s.dismissed && s.goals.none { g -> g.id == it.id } }
            .map { Goal(it.id, it.title, it.why, "claude") }
        val all = s.goals + goals
        val tasks = plan.tasks.filter { it.id !in s.dismissed && s.tasks.none { t -> t.id == it.id } }
            .map { Task(it.id, it.title, s.day, it.goalId?.takeIf { g -> all.any { x -> x.id == g } }, minutes = it.minutes.coerceIn(5, 240), source = "claude") }
        // An unfinished synced task the new plan dropped is stale, unless the user scheduled it.
        val planned = plan.tasks.map { it.id }.toSet()
        val kept = s.tasks.filter { it.source != "claude" || it.done || it.id in planned || it.start != null || it.remind }
        return s.copy(goals = all, tasks = kept + tasks, syncedAt = plan.generatedAt, syncContext = plan.context)
    }

    /** Stops blocking, reminders and the focus timer. Allowed under Strict Mode on purpose: the person comes first. */
    fun pause(s: AppState) = s.copy(paused = true, restDays = s.restDays + s.day, focus = FocusTimer(s.focus.minutes))

    fun resume(s: AppState) = s.copy(paused = false)

    fun countShield(s: AppState): AppState {
        val today = s.screen[s.day] ?: ScreenDay()
        return s.copy(screen = s.screen + (s.day to today.copy(shields = today.shields + 1)))
    }

    /** Finishes the focus block if its time has passed and checks off Deep Work. */
    fun settleFocus(s: AppState, now: Long): AppState {
        val end = s.focus.endsAt ?: return s
        if (now < end) return s
        val cleared = s.copy(focus = FocusTimer(s.focus.minutes))
        // A block that ended yesterday must not earn credit for today.
        val endedToday = Instant.ofEpochMilli(end).atZone(ZoneId.systemDefault()).toLocalDate().toString() == s.day
        val open = s.habits.any { it.id == FOCUS_HABIT_ID } && FOCUS_HABIT_ID !in s.doneIds
        return if (endedToday && open) toggleHabit(cleared, FOCUS_HABIT_ID) else cleared
    }
}

val defaultHabits = listOf(
    Habit("workout", "Workout / Training", "strength"),
    Habit(FOCUS_HABIT_ID, "Deep Work / Study 45m", "focus"),
    Habit("read", "Read 15 Pages", "book"),
    Habit("water", "Hydration 2L", "drop"),
)

fun dayLetter(iso: Int): String = DayOfWeek.of(iso).name.take(1)
