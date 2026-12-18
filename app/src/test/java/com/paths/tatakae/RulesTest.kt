package com.paths.tatakae

import com.paths.tatakae.data.*
import com.paths.tatakae.eren.Voice
import com.paths.tatakae.service.*
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.w3c.dom.Element
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import javax.xml.parsers.DocumentBuilderFactory

class RulesTest {
    private val monday = LocalDate.of(2026, 12, 14)
    private val fresh = AppState().rolledTo(monday)
    private val t0 = monday.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    // Feed detection against the captured screens

    private fun cover(dump: String, hideIds: Boolean = false): Int? {
        val stream = javaClass.getResourceAsStream("/$dump")
        assumeNotNull(stream)
        val all = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream).getElementsByTagName("node")
            .let { l -> (0 until l.length).map { l.item(it) as Element } }
        fun Element.tab() = TabNode(
            getAttribute("selected") == "true", true, Regex("\\d+").findAll(getAttribute("bounds")).elementAt(1).value.toInt(),
        )
        return FeedDetector.coverHeight(
            2340,
            byId = { id -> if (hideIds) null else all.firstOrNull { it.getAttribute("resource-id") == id }?.tab() },
            byLabel = { label -> all.firstOrNull { it.getAttribute("content-desc") == label }?.tab() },
        )
    }

    @Test fun feedIsCoveredAboveTheTabBar() {
        assertEquals(2012, cover("fyp.xml"))
        assertTrue(cover("fyp.xml")!! < 2049)
    }
    @Test fun inboxIsNeverCovered() = assertNull(cover("dms.xml"))
    @Test fun renamedIdsFallBackToLabel() {
        assertEquals(2012, cover("fyp.xml", hideIds = true))
        assertNull(cover("dms.xml", hideIds = true))
    }
    @Test fun screensWithoutTabBarAreLeftAlone() = assertNull(FeedDetector.coverHeight(2340, { null }, { null }))

    @Test fun shortVideoSurfaces() {
        val all = Surface.entries.toSet()
        val reels = "com.instagram.android:id/"
        fun find(pkg: String, nodes: Map<String, TabNode>, on: Set<Surface> = all, activity: String? = null) =
            SurfaceDetector.find(pkg, on, 2340, activity) { nodes[it] }
        val tab = mapOf("${reels}clips_tab" to TabNode(true, true, 2050, 146))
        assertEquals(2050, find(INSTAGRAM, tab)?.bottom)
        assertNull(find(INSTAGRAM, tab, emptySet()))
        assertNull(find(INSTAGRAM, mapOf("${reels}clips_tab" to TabNode(false, true, 2050, 146))))
        assertNull(find(INSTAGRAM, mapOf("${reels}clips_viewer_view_pager" to TabNode(false, true, 500, 600))))
        assertNull(find(INSTAGRAM, mapOf("${reels}clips_viewer_view_pager" to TabNode(false, true, 0, 2200)))!!.bottom)
        assertEquals(Surface.YOUTUBE_SHORTS, find(YOUTUBE, mapOf("$YOUTUBE:id/reel_recycler" to TabNode(false, true, 0, 2000)))?.surface)
        val friends = mapOf("$TIKTOK:id/q3y" to TabNode(true, true, 2049, 147))
        assertEquals(2012, find(TIKTOK, friends)?.bottom)
        assertEquals(Surface.TIKTOK_SEARCH, find(TIKTOK, emptyMap(), activity = "com.ss.android.ugc.aweme.search.activity.SearchResultActivity")?.surface)
        assertNull(find(TIKTOK, emptyMap(), activity = "com.ss.android.ugc.aweme.im.ChatRoomActivity"))
    }

    // Sessions

    @Test fun eachSessionNeedsItsOwnHabit() {
        assertEquals(FeedStatus.NEEDS_HABIT, fresh.feedStatus(t0))
        assertEquals(fresh, Rules.startSession(fresh, t0))

        val one = Rules.startSession(Rules.toggleHabit(fresh, "read"), t0)
        assertEquals(FeedStatus.ACTIVE, one.feedStatus(t0 + SESSION_MS - 1))
        val after = t0 + SESSION_MS
        assertEquals(FeedStatus.NEEDS_HABIT, one.feedStatus(after))

        val two = Rules.startSession(Rules.toggleHabit(one, "water"), after)
        assertEquals(2, two.sessionsUsed)
        val spent = Rules.toggleHabit(two, "workout")
        assertEquals(FeedStatus.SPENT, spent.feedStatus(after + SESSION_MS))
        assertEquals(2, Rules.startSession(spent, after + SESSION_MS).sessionsUsed)
    }
    @Test fun clockSetBackEndsSession() =
        assertEquals(0, Rules.startSession(Rules.toggleHabit(fresh, "read"), t0).sessionLeft(t0 - 1))
    @Test fun midnightResetsSessionsAndStrictButKeepsHistory() {
        val s = Rules.startSession(Rules.toggleHabit(fresh, "read"), t0).copy(strictDay = fresh.day)
        val next = s.rolledTo(monday.plusDays(1))
        assertTrue(s.strict); assertFalse(next.strict)
        assertEquals(0, next.sessionsUsed); assertNull(next.sessionStart)
        assertEquals(0, next.doneCount); assertEquals(1, next.streak)
        assertEquals(.25f, next.ratio(monday))
        assertEquals(0, s.rolledTo(monday.plusDays(2)).streak)
    }

    // Strict Mode

    @Test fun strictOnlyAllowsTighterRules() {
        val w = QuietWindow("q", "Sleep", 1320, 360)
        val s = fresh.copy(limits = mapOf("a" to 30), quiet = listOf(w), strictDay = fresh.day)
        assertEquals(s, Rules.saveHabit(s, Habit("x", "Easy")))
        assertEquals(s, Rules.deleteHabit(s, "read"))
        assertEquals(s, Rules.setLimit(s, "a", 60))
        assertEquals(s, Rules.setLimit(s, "a", null))
        assertEquals(15, Rules.setLimit(s, "a", 15).limits["a"])
        assertEquals(20, Rules.setLimit(s, "b", 20).limits["b"])
        assertEquals(s, Rules.deleteQuiet(s, "q"))
        assertEquals(s, Rules.saveQuiet(s, w.copy(end = 1330)))
    }

    // Focus, quiet windows, usage

    @Test fun finishedFocusChecksDeepWork() {
        val s = fresh.copy(focus = FocusTimer(25, endsAt = t0))
        assertTrue(Rules.settleFocus(s, t0 - 1).focus.running)
        val done = Rules.settleFocus(s, t0)
        assertTrue(FOCUS_HABIT_ID in done.doneIds); assertTrue(done.focus.idle)
        assertEquals(0, Rules.settleFocus(s.rolledTo(monday.plusDays(1)), t0 + 86_400_000).doneCount)
    }
    @Test fun overnightWindowBelongsToItsStartDay() {
        val w = QuietWindow("q", "Sleep", 22 * 60, 6 * 60, setOf(1))
        fun at(d: Long, h: Int) = LocalDateTime.of(monday.plusDays(d), java.time.LocalTime.of(h, 0))
        assertTrue(w.contains(at(0, 23))); assertTrue(w.contains(at(1, 5)))
        assertFalse(w.contains(at(0, 5))); assertFalse(w.contains(at(1, 6))); assertFalse(w.contains(at(1, 23)))
    }
    @Test fun usageClipsAtMidnightAndMergesScreens() {
        val u = UsageTally(1000)
        u.open("a", "One", 500); u.open("a", "Two", 1500); u.close("a", "One", 1600); u.close("a", "Two", 2000)
        u.close("a", "Two", 2100); u.open("b", "X", 2000); u.closeAll(2500)
        assertEquals(mapOf("a" to 1000L, "b" to 500L), u.totals.toMap())
    }

    // Planner and sync

    @Test fun syncAddsOnceAndRespectsDeletes() {
        val plan = SyncPlan(1, listOf(SyncGoal("g", "Ship")), listOf(SyncTask("a", "One", "g"), SyncTask("b", "Two", "missing")), "ctx")
        val s = Rules.applySync(fresh, plan)
        assertEquals(listOf("g", null), s.tasks.map { it.goalId })
        assertEquals(s, Rules.applySync(s, plan))
        val edited = Rules.deleteTask(Rules.toggleTask(s, "a", t0), "b")
        val again = Rules.applySync(edited, plan.copy(generatedAt = 2))
        assertEquals(listOf("a"), again.tasks.map { it.id }); assertTrue(again.tasks.single().done)
        val empty = Rules.applySync(s.copy(tasks = s.tasks.map { if (it.id == "b") it.copy(start = 600) else it }), SyncPlan(2))
        assertEquals(listOf("b"), empty.tasks.map { it.id })
    }
    @Test fun unfinishedTasksCarryOver() {
        val s = fresh.copy(tasks = listOf(Task("a", "A", fresh.day), Task("b", "B", fresh.day, doneAt = 1), Task("c", "C", fresh.day, start = 60)))
        assertEquals(listOf("c", "a", "b"), s.tasksToday.map { it.id })
        assertEquals(listOf("c", "a"), s.rolledTo(monday.plusDays(1)).tasksToday.map { it.id })
    }

    // Pause

    @Test fun feelingBadPausesEverything() {
        listOf("i feel really bad", "im feeling really bad rn", "I feel really b ad", "I feel like shit", "I\u2019m so overwhelmed", "stop everything", "stop all process's")
            .forEach { assertTrue(it, Voice.wantsPause(it)) }
        listOf("I feel bad for him", "I don't feel bad anymore", "not feeling bad today", "im bad at math", "plan my day", "I feel ready")
            .forEach { assertFalse(it, Voice.wantsPause(it)) }
    }
    @Test fun pauseProtectsStreakAndIgnoresStrict() {
        val s = Rules.toggleHabit(fresh, "read").copy(strictDay = fresh.day, focus = FocusTimer(25, endsAt = t0))
        val p = Rules.pause(s)
        assertTrue(p.paused); assertTrue(p.focus.idle)
        val back = Rules.resume(p.rolledTo(monday.plusDays(3)))
        assertFalse(back.paused); assertEquals(1, back.streak)
        assertEquals(2, Rules.toggleHabit(back, "read").streak)
        assertEquals(0, s.rolledTo(monday.plusDays(3)).streak)
    }
}
