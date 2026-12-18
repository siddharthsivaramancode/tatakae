package com.paths.tatakae

import com.paths.tatakae.data.*
import com.paths.tatakae.service.StatsJobs
import com.paths.tatakae.service.TIKTOK
import com.paths.tatakae.widget.TatakaeWidget
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class StatsTest {
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 16)
    private val base = AppState().rolledTo(today)
    private val week = Stats.last(today, 7)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = d.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private fun back(n: Int) = today.minusDays(n.toLong())

    /** Index 0 is today, 1 is yesterday. A null is an unmeasured day. */
    private fun screen(vararg tiktok: Int?) = tiktok.withIndex().mapNotNull { (i, t) ->
        t?.let { back(i).toString() to ScreenDay(total = 100 + it, tiktok = it) }
    }.toMap()

    private fun kept(id: String, vararg ago: Int) =
        base.copy(history = (0..13).associate { back(it).toString() to DayRecord(if (it in ago) setOf(id) else emptySet(), 4) })

    // Screen log

    private fun use(pkg: String, from: Long, to: Long) =
        listOf(UseEvent(UseEvent.Kind.OPEN, pkg, "a", from), UseEvent(UseEvent.Kind.CLOSE, pkg, "a", to))

    private fun days(events: List<UseEvent>) = ScreenLog.days(events.sortedBy { it.at }, today, 3, at(today, 12), zone, setOf("home"))

    @Test fun useAcrossMidnightIsSplitBetweenDays() {
        val d = days(use("x", at(back(3), 10), at(back(3), 11)) + use(TIKTOK, at(back(2), 23, 40), at(back(1), 0, 15)))
        assertEquals(20, d[back(2).toString()]!!.tiktok)
        assertEquals(15, d[back(1).toString()]!!.tiktok)
    }

    @Test fun daysAndroidHasPartlyForgottenAreLeftOut() {
        val d = days(use("x", at(back(2), 10), at(back(2), 11)) + use("x", at(today, 8), at(today, 9)))
        assertEquals(setOf(today.toString(), back(1).toString()), d.keys)
        assertEquals(60, d[today.toString()]!!.total)
    }

    @Test fun summaryHidesLaunchersAndKeepsEightApps() {
        val d = ScreenLog.summarise((1..10).associate { "app$it" to it * 60_000L } + ("home" to 9_000_000L), setOf("home"))
        assertEquals(55, d.total)
        assertEquals(8, d.apps.size)
        assertFalse("app2" in d.apps)
    }

    @Test fun savedDaysOnlyGrowAndKeepShields() {
        val y = back(1).toString()
        val t = today.toString()
        val old = mapOf(y to ScreenDay(90, 10, shields = 4), t to ScreenDay(50, shields = 2))
        val less = ScreenLog.merge(old, mapOf(y to ScreenDay(30), t to ScreenDay(40)), today)
        assertEquals(old[y], less[y])
        assertEquals(ScreenDay(40, shields = 2), less[t])
        assertEquals(ScreenDay(95, shields = 4), ScreenLog.merge(old, mapOf(y to ScreenDay(95)), today)[y])
        assertTrue(ScreenLog.merge(emptyMap(), mapOf(y to ScreenDay()), today).isEmpty())
    }

    // Trends

    @Test fun averagesSkipTodayAndUnmeasuredDays() {
        val t = Stats.trend(base.copy(screen = screen(999, 10, null, 20)), week, today)
        assertEquals(2, t.fullDays)
        assertEquals(15, t.tiktok)
        assertNull(t.tiktokChange)
        assertNull(t.bars[4].day)
        assertEquals(7, t.bars.size)
    }

    @Test fun zeroTiktokIsDataButAShieldOnlyRowIsNot() {
        val s = base.copy(screen = screen(null, 0) + (back(2).toString() to ScreenDay(shields = 3)))
        assertEquals(0, Stats.trend(s, week, today).tiktok)
        assertNull(Stats.measured(s, back(2)))
        assertEquals(3, Stats.shields(s, week))
        assertNull(Stats.shields(base, week))
    }

    @Test fun changeComparesWithThePreviousPeriod() {
        val s = base.copy(screen = screen(0, 10, 10, 10, 10, 10, 10, 30, 30, 30, 30, 30, 30, 30))
        assertEquals(-20, Stats.trend(s, week, today).tiktokChange)
        assertNull(Stats.trend(s, Stats.last(today, 30), today).tiktokChange)
    }

    @Test fun timeSavedNeedsABaselineAndCanBeNegative() {
        val six = base.copy(screen = screen(5, 1, 1, 1, 1, 1, 1))
        assertEquals(Saved.Measuring(6), Stats.saved(six, week, today))
        assertNull(Stats.timeSaved(six, week, today))
        assertNull(Stats.timeSaved(base.copy(screen = screen(5, 1, 1, 1, 1, 1, 1, 1)), week, today))
        val first = arrayOf<Int?>(60, 60, 60, 60, 60, 60, 60)
        assertEquals(50, Stats.timeSaved(base.copy(screen = screen(0, 20, 50, *first)), week, today))
        assertEquals(-30, Stats.timeSaved(base.copy(screen = screen(0, 90, *first)), week, today))
    }

    @Test fun topAppsAddUpAcrossDays() {
        val s = base.copy(screen = mapOf(
            today.toString() to ScreenDay(50, apps = mapOf("a" to 20, "b" to 30)),
            back(1).toString() to ScreenDay(20, apps = mapOf("a" to 20)),
        ))
        assertEquals(listOf(AppUse("a", 40), AppUse("b", 30)), Stats.topApps(s, week))
    }

    // Habits

    @Test fun anUnfinishedTodayDoesNotCountAgainstAHabit() {
        fun read(s: AppState) = Stats.habits(s, week, today).first { it.habit.id == "read" }.let { it.kept to it.due }
        assertEquals(2 to 6, read(kept("read", 1, 2)))
        assertEquals(3 to 7, read(kept("read", 0, 1, 2)))
    }

    @Test fun anAddedHabitCountsFromItsFirstKeptDay() {
        val s = kept("new", 3).let { it.copy(habits = it.habits + Habit("new", "New") + Habit("never", "Never")) }
        val stats = Stats.habits(s, week, today).associate { it.habit.id to (it.kept to it.due) }
        assertEquals(1 to 3, stats["new"])
        assertEquals(0 to 0, stats["never"])
    }

    @Test fun bestStreakFindsTheLongestRun() {
        assertEquals(4, Stats.bestStreak(kept("read", 0, 1, 5, 6, 7, 8)))
        assertEquals(0, Stats.bestStreak(base))
    }

    @Test fun tasksCountByTheDayTheyWereFinished() {
        val s = base.copy(tasks = listOf(
            Task("a", "A", "2026-12-01", doneAt = at(today, 9)),
            Task("b", "B", today.toString()),
            Task("c", "C", "2026-11-01", doneAt = at(back(20), 9)),
        ))
        assertEquals(1, Stats.tasksDone(s, week))
        assertEquals(2, Stats.tasksDone(s, Stats.last(today, 30)))
    }

    // Review

    @Test fun reviewCoversTheCurrentWeekOnlyOnSunday() {
        assertEquals(Period(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 13)), Stats.reviewWeek(today))
        assertEquals(Period(LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 20)), Stats.reviewWeek(LocalDate.of(2026, 12, 20)))
    }

    @Test fun reviewRanksHabitsAndSuggestsAFix() {
        val all = setOf("workout", FOCUS_HABIT_ID, "water")
        val s = base.copy(history = (0..13).associate { back(it).toString() to DayRecord(if (it == 4) all + "read" else all, 4) })
        val r = Stats.review(s, today)
        assertEquals("read", r.weakest!!.habit.id)
        assertEquals(1f, r.strongest!!.ratio)
        assertEquals(22 to 28, r.kept to r.due)
        assertEquals("Set a reminder for Read 15 Pages. It was kept 1 of 7 days without one.", Stats.suggestion(s, r, emptyMap()))
        val timed = s.copy(habits = s.habits.map { if (it.id == "read") it.copy(reminder = 18 * 60) else it })
        assertTrue(Stats.suggestion(timed, Stats.review(timed, today), emptyMap())!!.startsWith("Move the Read 15 Pages reminder. At 18:00"))
    }

    @Test fun suggestionFallsBackToAnUnlimitedApp() {
        val s = base.copy(screen = mapOf(back(4).toString() to ScreenDay(200, apps = mapOf("phone" to 110, "ig" to 80))))
        val r = Stats.review(s, today)
        val names = mapOf("ig" to "Instagram")
        assertEquals("Limit Instagram to 60 minutes a day. It averaged 80.", Stats.suggestion(s, r, names))
        assertTrue(Stats.suggestion(s.copy(limits = mapOf("ig" to 60)), r, names)!!.startsWith("Keep the plan"))
        assertNull(Stats.suggestion(base, Stats.review(base, today), emptyMap()))
    }

    @Test fun reviewIsScheduledForSundayEvening() {
        val sunday = LocalDate.of(2026, 12, 20).atTime(19, 0)
        assertEquals(sunday, StatsJobs.nextReview(today.atTime(9, 0)))
        assertEquals(sunday, StatsJobs.nextReview(sunday.minusMinutes(1)))
        assertEquals(sunday.plusWeeks(1), StatsJobs.nextReview(sunday))
    }

    // Widget

    @Test fun widgetShowsTheDayAndResetsAtMidnight() {
        val t = at(today, 14)
        val s = Rules.startSession(Rules.toggleHabit(base, "read"), t)
            .copy(tasks = listOf(Task("a", "Essay", today.toString(), start = 18 * 60)))
        val open = TatakaeWidget.face(s, t + 60_000)
        assertEquals("Open to 14:30", open.status)
        assertEquals(t + SESSION_MS, open.endsAt)
        assertEquals(listOf("1/2", "1/4", "1", "18:00", "Essay"), listOf(open.sessions, open.habits, open.streak, open.taskTime, open.task))
        assertTrue(TatakaeWidget.face(s, t + SESSION_MS).locked)
        val next = TatakaeWidget.face(s, at(today.plusDays(1), 0, 1))
        assertEquals(listOf("Locked", "2/2", "0/4", "1", "Essay"), listOf(next.status, next.sessions, next.habits, next.streak, next.task))
    }
}
