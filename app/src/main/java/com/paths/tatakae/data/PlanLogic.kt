package com.paths.tatakae.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters

val FOCUS_RANGE = 10..180
private val TASK_MINUTES = 5..240
private const val UNTIMED = 1440

/** Pure helpers behind the planner screen and its alarms. */
object PlanLogic {
    private val clockOrder = compareBy<Task>({ it.start ?: UNTIMED }, { it.done }, { it.day })

    /** Today includes unfinished tasks from earlier days. Finished tasks keep their place on the timeline. */
    fun tasksOn(s: AppState, date: LocalDate): List<Task> =
        (if (date == s.date) s.tasksToday else s.tasks.filter { it.day == date.toString() }).sortedWith(clockOrder)

    fun carried(s: AppState, t: Task) = !t.done && t.day < s.date.toString()

    fun week(date: LocalDate): List<LocalDate> =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { mon -> (0L..6L).map(mon::plusDays) }

    fun planned(tasks: List<Task>) = tasks.sumOf { it.minutes.toLong() }

    fun left(tasks: List<Task>) = planned(tasks.filterNot { it.done })

    /** Open timed tasks that share time with [t]. Touching ends do not count, and a finished task blocks nothing. */
    fun clashes(t: Task, tasks: List<Task>): List<Task> {
        val start = t.start ?: return emptyList()
        if (t.done) return emptyList()
        return tasks.filter { o ->
            val other = o.start
            o.id != t.id && !o.done && other != null && start < other + o.minutes && other < start + t.minutes
        }
    }

    /** How many timed tasks sit above the "now" line. */
    fun nowIndex(timed: List<Task>, minute: Int) = timed.count { (it.start ?: UNTIMED) <= minute }

    fun goalTasks(s: AppState, goalId: String): List<Task> = s.tasks.filter { it.goalId == goalId }
        // Carried tasks belong to today, so they must not outrank a timed task of today by their old date.
        .sortedWith(compareBy({ it.done }, { maxOf(it.day, s.date.toString()) }, { it.start ?: UNTIMED }))

    fun nextStep(s: AppState, goalId: String) = goalTasks(s, goalId).firstOrNull { !it.done }

    /** Five minute steps up to an hour, then quarter hours. */
    fun stepMinutes(minutes: Int, step: Int): Int {
        val size = if (minutes > 60 || (minutes == 60 && step > 0)) 15 else 5
        return (minutes + step * size).coerceIn(TASK_MINUTES)
    }

    /** The next half hour today, or 09:00 on any other day. */
    fun suggestedStart(day: LocalDate, now: LocalDateTime): Int =
        if (day != now.toLocalDate()) 9 * 60
        else ((now.hour * 60 + now.minute) / 30 * 30 + 30).coerceAtMost(23 * 60 + 30)

    /** Leaves a running or paused block alone. */
    fun startFocus(s: AppState, task: Task, now: Long): AppState {
        if (!s.focus.idle) return s
        val minutes = task.minutes.coerceIn(FOCUS_RANGE)
        return s.copy(focus = FocusTimer(minutes, endsAt = now + minutes * 60_000L))
    }

    /** Saves an edit without undoing a check-off that happened while the editor was open. */
    fun saveEdit(s: AppState, t: Task): AppState {
        val current = s.tasks.firstOrNull { it.id == t.id }
        return Rules.saveTask(s, if (current == null) t else t.copy(doneAt = current.doneAt))
    }

    /** When the reminder is due, or null if there is none still to come. */
    fun reminderAt(t: Task, now: LocalDateTime): LocalDateTime? {
        val start = t.start ?: return null
        if (!t.remind || t.done) return null
        return LocalDate.parse(t.day).atTime(start / 60, start % 60).takeIf { it.isAfter(now) }
    }

    /** Checked again when the alarm fires, because the task may have changed since it was set. */
    fun shouldRemind(t: Task, now: LocalDateTime) =
        t.remind && !t.done && t.start != null && t.day == now.toLocalDate().toString() && now.hour * 60 + now.minute >= t.start

    /** Null when nothing is left, which means no notification. */
    fun eveningSummary(s: AppState): String? {
        fun count(n: Int, word: String) = if (n == 0) null else "$n $word${if (n == 1) "" else "s"}"
        val parts = listOfNotNull(
            count(s.dueToday.count { it.id !in s.doneIds }, "habit"),
            count(s.tasksToday.count { !it.done }, "task"),
        )
        return if (parts.isEmpty()) null else parts.joinToString(" and ") + " left today."
    }
}
