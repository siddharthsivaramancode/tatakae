package com.paths.tatakae.data

import com.paths.tatakae.service.TIKTOK
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

data class Period(val from: LocalDate, val to: LocalDate) {
    val days: List<LocalDate> get() = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.toList()
    operator fun contains(d: LocalDate) = d in from..to
}

/** [day] is null when nothing was measured, which is not the same as zero. */
data class ScreenBar(val date: LocalDate, val day: ScreenDay?)

/** Averages cover full measured days only. Changes are minutes per day against the previous period. */
data class Trend(
    val bars: List<ScreenBar>,
    val fullDays: Int,
    val total: Int?,
    val tiktok: Int?,
    val totalChange: Int?,
    val tiktokChange: Int?,
)

/** [due] is 0 when there is nothing to judge the habit on. */
data class HabitStat(val habit: Habit, val kept: Int, val due: Int) {
    val ratio get() = if (due == 0) 0f else kept / due.toFloat()
}

sealed interface Saved {
    /** Fewer than seven full days exist. */
    data class Measuring(val days: Int) : Saved
    /** [minutes] is null until a full day after the baseline falls in the period. Negative means more TikTok than before. */
    data class Ready(val baseline: Int, val minutes: Int?, val days: Int) : Saved
}

data class AppUse(val pkg: String, val minutes: Int)

data class WeekReview(
    val period: Period,
    val kept: Int,
    val due: Int,
    val trend: Trend,
    val shields: Int?,
    val tasks: Int,
    val strongest: HabitStat?,
    val weakest: HabitStat?,
) {
    val empty get() = due == 0 && trend.bars.all { it.day == null } && tasks == 0
}

object Stats {
    const val BASELINE_DAYS = 7
    /** A habit needs this many due days in a week before it can be ranked. */
    private const val MIN_DUE = 2

    fun last(today: LocalDate, days: Int) = Period(today.minusDays(days - 1L), today)

    /** The week ending today on a Sunday, otherwise the last full week. */
    fun reviewWeek(today: LocalDate): Period {
        val sunday = if (today.dayOfWeek == DayOfWeek.SUNDAY) today else today.minusDays(today.dayOfWeek.value.toLong())
        return Period(sunday.minusDays(6), sunday)
    }

    /** A row holding only a shield count has no measured time. */
    fun measured(s: AppState, d: LocalDate): ScreenDay? = s.screen[d.toString()]?.takeIf { it.total > 0 }

    fun trend(s: AppState, p: Period, today: LocalDate): Trend {
        val size = p.days.size
        fun full(x: Period) = x.days.filter { it < today }.mapNotNull { measured(s, it) }
        val now = full(p)
        val before = full(Period(p.from.minusDays(size.toLong()), p.from.minusDays(1)))
        val comparable = minOf(now.size, before.size) >= (size + 1) / 2
        fun change(of: (ScreenDay) -> Int) = if (comparable) now.mean(of)!! - before.mean(of)!! else null
        return Trend(
            p.days.map { ScreenBar(it, measured(s, it)) }, now.size,
            now.mean { it.total }, now.mean { it.tiktok }, change { it.total }, change { it.tiktok },
        )
    }

    private fun List<ScreenDay>.mean(of: (ScreenDay) -> Int): Int? = if (isEmpty()) null else map(of).average().roundToInt()

    /** Minutes of TikTok avoided in the period, against the average of the first seven full measured days. */
    fun saved(s: AppState, p: Period, today: LocalDate): Saved {
        val all = s.screen.keys.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
            .filter { it < today }.sorted().mapNotNull { d -> measured(s, d)?.let { d to it.tiktok } }
        if (all.size < BASELINE_DAYS) return Saved.Measuring(all.size)
        val baseline = all.take(BASELINE_DAYS).map { it.second }.average()
        val after = all.drop(BASELINE_DAYS).filter { it.first in p }
        val minutes = if (after.isEmpty()) null else after.sumOf { baseline - it.second }.roundToInt()
        return Saved.Ready(baseline.roundToInt(), minutes, after.size)
    }

    fun timeSaved(s: AppState, p: Period, today: LocalDate): Int? = (saved(s, p, today) as? Saved.Ready)?.minutes

    /** Built from each day's eight largest apps, so small apps can be undercounted. */
    fun topApps(s: AppState, p: Period, count: Int = 5): List<AppUse> =
        p.days.mapNotNull { measured(s, it) }.flatMap { it.apps.entries }
            .groupBy({ it.key }, { it.value }).map { AppUse(it.key, it.value.sum()) }
            .sortedByDescending { it.minutes }.take(count)

    /**
     * History stores how many habits were due, not which, so past due days use the current schedule.
     * A habit the user added counts from the first day it was kept, since its creation date is unknown.
     * Today only counts once kept.
     */
    fun habits(s: AppState, p: Period, today: LocalDate): List<HabitStat> = s.habits.map { h ->
        val keptDays = s.history.filterValues { h.id in it.done }.keys
        val since = if (defaultHabits.any { it.id == h.id }) "" else keptDays.minOrNull()
        val due = if (since == null) emptyList() else p.days.filter { d ->
            val key = d.toString()
            key in keptDays || (d < today && key in s.history && key >= since && d.dayOfWeek.value in h.days)
        }
        HabitStat(h, due.count { it.toString() in keptDays }, due.size)
    }

    fun bestStreak(s: AppState): Int {
        val kept = s.history.filterValues { it.done.isNotEmpty() }.keys
            .mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.sorted()
        var best = 0
        var run = 0
        var last: LocalDate? = null
        for (d in kept) {
            run = if (last?.plusDays(1) == d) run + 1 else 1
            best = maxOf(best, run)
            last = d
        }
        return best
    }

    fun tasksDone(s: AppState, p: Period, zone: ZoneId = ZoneId.systemDefault()): Int =
        s.tasks.count { t -> t.doneAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() in p } == true }

    /** Null when no day in the period has a row. */
    fun shields(s: AppState, p: Period): Int? =
        p.days.mapNotNull { s.screen[it.toString()] }.takeIf { it.isNotEmpty() }?.sumOf { it.shields }

    fun review(s: AppState, today: LocalDate): WeekReview {
        val p = reviewWeek(today)
        val rows = p.days.mapNotNull { d -> s.history[d.toString()]?.let { d to it } }
        val ranked = habits(s, p, today).filter { it.due >= MIN_DUE }
        val best = ranked.maxWithOrNull(compareBy({ it.ratio }, { it.kept }))
        return WeekReview(
            period = p,
            kept = rows.sumOf { it.second.done.size },
            due = rows.sumOf { (d, r) -> if (d < today) r.due else r.done.size },
            trend = trend(s, p, today),
            shields = shields(s, p),
            tasks = tasksDone(s, p),
            strongest = best,
            weakest = ranked.minByOrNull { it.ratio }?.takeIf { it.ratio < best!!.ratio },
        )
    }

    /** One next step. [names] maps the apps that may be limited to their labels. Null when there is nothing to go on. */
    fun suggestion(s: AppState, r: WeekReview, names: Map<String, String>): String? {
        if (r.empty) return null
        val low = r.weakest ?: r.strongest
        if (low != null && low.ratio < .6f) {
            val tally = "kept ${low.kept} of ${low.due} days"
            val at = low.habit.reminder
            return if (at == null) "Set a reminder for ${low.habit.title}. It was $tally without one."
            else "Move the ${low.habit.title} reminder. At %02d:%02d it was $tally.".format(java.util.Locale.ROOT, at / 60, at % 60)
        }
        val rise = r.trend.tiktokChange
        if (rise != null && rise >= 5) return "Use one TikTok session a day instead of two. Daily time rose by ${rise}m."
        val days = r.trend.bars.count { it.day != null }
        topApps(s, r.period).firstOrNull { it.pkg != TIKTOK && it.pkg !in s.limits && it.pkg in names && it.minutes / days >= 60 }?.let {
            val daily = it.minutes / days
            return "Limit ${names[it.pkg]} to ${daily * 3 / 4 / 15 * 15} minutes a day. It averaged $daily."
        }
        return "Keep the plan as it is. Nothing slipped far enough to change."
    }
}
