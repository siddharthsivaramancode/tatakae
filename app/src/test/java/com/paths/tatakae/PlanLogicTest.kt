package com.paths.tatakae

import com.paths.tatakae.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PlanLogicTest {
    private val today = LocalDate.of(2026, 12, 16)
    private val base = AppState().rolledTo(today)

    private fun task(id: String, start: Int? = null, minutes: Int = 30, day: LocalDate = today, done: Boolean = false, goal: String? = null) =
        Task(id, id, day.toString(), goal, start, minutes, if (done) 1L else null)

    private fun List<Task>.ids() = map { it.id }

    @Test fun todayCarriesOpenTasksAndKeepsDoneOnesInPlace() {
        val s = base.copy(tasks = listOf(
            task("any"), task("late", 900), task("early", 480, done = true),
            task("old", day = today.minusDays(2)), task("oldDone", day = today.minusDays(2), done = true),
            task("tomorrow", 60, day = today.plusDays(1)),
        ))
        assertEquals(listOf("early", "late", "old", "any"), PlanLogic.tasksOn(s, today).ids())
        assertEquals(listOf("old", "oldDone"), PlanLogic.tasksOn(s, today.minusDays(2)).ids())
        assertEquals(listOf("tomorrow"), PlanLogic.tasksOn(s, today.plusDays(1)).ids())
        assertEquals(listOf("old"), s.tasks.filter { PlanLogic.carried(s, it) }.ids())
    }

    @Test fun weekStartsOnMondayAcrossYears() {
        val week = PlanLogic.week(LocalDate.of(2027, 1, 1))
        assertEquals(LocalDate.of(2026, 12, 28), week.first())
        assertEquals(LocalDate.of(2027, 1, 3), week.last())
        assertEquals(today.minusDays(2), PlanLogic.week(today.minusDays(2)).first())
    }

    @Test fun clashesIgnoreTouchingDoneAndUntimed() {
        val a = task("a", 540, 60)
        val all = listOf(a, task("inside", 550, 10), task("touch", 600), task("before", 510), task("tail", 599, 5), task("done", 540, done = true), task("any"))
        assertEquals(listOf("inside", "tail"), PlanLogic.clashes(a, all).ids())
        assertTrue(PlanLogic.clashes(task("any"), all).isEmpty())
        assertTrue(PlanLogic.clashes(a.copy(doneAt = 1), all).isEmpty())
    }

    @Test fun sumsAndNowLine() {
        val all = listOf(task("a", 540, 60, done = true), task("b", 600, 45), task("c", 700, 15))
        assertEquals(120L, PlanLogic.planned(all))
        assertEquals(60L, PlanLogic.left(all))
        assertEquals(0, PlanLogic.nowIndex(all, 539))
        assertEquals(2, PlanLogic.nowIndex(all, 600))
        assertEquals(3, PlanLogic.nowIndex(all, 1439))
    }

    @Test fun nextStepTreatsCarriedAsToday() {
        val s = base.copy(tasks = listOf(
            task("future", 60, day = today.plusDays(1), goal = "g"), task("carried", day = today.minusDays(3), goal = "g"),
            task("timed", 600, goal = "g"), task("done", 60, done = true, goal = "g"), task("other", 10),
        ))
        assertEquals(listOf("timed", "carried", "future", "done"), PlanLogic.goalTasks(s, "g").ids())
        assertEquals("timed", PlanLogic.nextStep(s, "g")?.id)
        assertNull(PlanLogic.nextStep(s, "none"))
    }

    @Test fun durationSteps() {
        assertEquals(60, PlanLogic.stepMinutes(55, 1))
        assertEquals(75, PlanLogic.stepMinutes(60, 1))
        assertEquals(60, PlanLogic.stepMinutes(75, -1))
        assertEquals(55, PlanLogic.stepMinutes(60, -1))
        assertEquals(5, PlanLogic.stepMinutes(5, -1))
        assertEquals(240, PlanLogic.stepMinutes(240, 1))
    }

    @Test fun suggestedStartStaysInsideTheDay() {
        assertEquals(870, PlanLogic.suggestedStart(today, today.atTime(14, 5)))
        assertEquals(1410, PlanLogic.suggestedStart(today, today.atTime(23, 50)))
        assertEquals(540, PlanLogic.suggestedStart(today.plusDays(1), today.atTime(14, 5)))
    }

    @Test fun focusClampsAndNeverReplacesABlock() {
        assertEquals(FocusTimer(10, 600_000L), PlanLogic.startFocus(base, task("a", minutes = 5), 0).focus)
        assertEquals(180, PlanLogic.startFocus(base, task("a", minutes = 240), 0).focus.minutes)
        val paused = base.copy(focus = FocusTimer(25, pausedLeft = 1000))
        assertSame(paused, PlanLogic.startFocus(paused, task("a"), 0))
        val running = base.copy(focus = FocusTimer(25, endsAt = 1000))
        assertSame(running, PlanLogic.startFocus(running, task("a"), 0))
    }

    @Test fun editKeepsACheckOffMadeMeanwhile() {
        val s = base.copy(tasks = listOf(task("a", done = true)))
        val saved = PlanLogic.saveEdit(s, task("a").copy(title = "new")).tasks.single()
        assertEquals("new", saved.title)
        assertTrue(saved.done)
        assertEquals(2, PlanLogic.saveEdit(s, task("b")).tasks.size)
    }

    @Test fun remindersOnlyForOpenFutureTasksThatAskedForOne() {
        val t = task("a", 600).copy(remind = true)
        val before = today.atTime(9, 0)
        assertEquals(today.atTime(10, 0), PlanLogic.reminderAt(t, before))
        assertNull(PlanLogic.reminderAt(t, today.atTime(10, 0)))
        assertNull(PlanLogic.reminderAt(t.copy(remind = false), before))
        assertNull(PlanLogic.reminderAt(t.copy(doneAt = 1), before))
        assertNull(PlanLogic.reminderAt(t.copy(start = null), before))
        assertTrue(PlanLogic.shouldRemind(t, today.atTime(10, 0)))
        assertFalse(PlanLogic.shouldRemind(t, before))
        assertFalse(PlanLogic.shouldRemind(t, today.plusDays(1).atTime(10, 0)))
    }

    @Test fun eveningSummaryCountsWhatIsLeft() {
        val habits = base.copy(habits = listOf(Habit("h", "H"))).synced()
        assertEquals("1 habit left today.", PlanLogic.eveningSummary(habits))
        val both = habits.copy(tasks = listOf(task("a"), task("old", day = today.minusDays(1)), task("next", day = today.plusDays(1))))
        assertEquals("1 habit and 2 tasks left today.", PlanLogic.eveningSummary(both))
        assertNull(PlanLogic.eveningSummary(Rules.toggleHabit(habits, "h")))
    }
}
