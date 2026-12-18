package com.paths.tatakae.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.paths.tatakae.MainActivity
import com.paths.tatakae.R
import com.paths.tatakae.data.AppState
import com.paths.tatakae.data.FeedStatus
import com.paths.tatakae.data.SESSIONS_PER_DAY
import com.paths.tatakae.data.Store
import com.paths.tatakae.service.StatsJobs
import com.paths.tatakae.ui.timeOfDay
import java.time.Instant
import java.time.ZoneId

/** Everything the widget shows. Equal faces need no redraw. */
data class WidgetFace(
    val status: String,
    val locked: Boolean,
    val sessions: String,
    val habits: String,
    val streak: String,
    val taskTime: String?,
    val task: String?,
    /** When an open session ends. */
    val endsAt: Long?,
)

class TatakaeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = update(context)

    companion object {
        private const val FULL_WIDTH = 220
        private const val FULL_HEIGHT = 130
        private const val BONE = 0xFFE8E6E1.toInt()
        private const val CRIMSON_TEXT = 0xFFDB6A62.toInt()

        /** Does nothing when no widget is placed. */
        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, TatakaeWidget::class.java))
            if (ids.isEmpty()) return
            val now = System.currentTimeMillis()
            val face = face(Store.state.value, now)
            for (id in ids) manager.updateAppWidget(id, views(context, face, compact(manager.getAppWidgetOptions(id))))
            face.endsAt?.let { StatsJobs.redrawAt(context, it) }
        }

        fun face(state: AppState, now: Long): WidgetFace {
            val at = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
            val s = state.rolledTo(at.toLocalDate())
            val status = s.feedStatus(now)
            val ends = if (status == FeedStatus.ACTIVE) now + s.sessionLeft(now) else null
            val task = s.nextTask
            return WidgetFace(
                status = if (s.paused) "Paused" else when (status) {
                    FeedStatus.ACTIVE -> "Open to " + Instant.ofEpochMilli(ends!!).atZone(at.zone).let { timeOfDay(it.hour * 60 + it.minute) }
                    FeedStatus.READY -> "Unlocked"
                    else -> "Locked"
                },
                locked = !s.paused && (status == FeedStatus.NEEDS_HABIT || status == FeedStatus.SPENT),
                sessions = "${s.sessionsLeft}/$SESSIONS_PER_DAY",
                habits = "${s.dueToday.count { it.id in s.doneIds }}/${s.dueToday.size}",
                streak = "${s.streak}",
                taskTime = task?.start?.let(::timeOfDay),
                task = task?.title,
                endsAt = ends,
            )
        }

        /** Portrait size is the minimum width by the maximum height. Launchers that report nothing get the full layout. */
        private fun compact(options: Bundle): Boolean {
            val w = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            val h = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            return w in 1 until FULL_WIDTH || h in 1 until FULL_HEIGHT
        }

        private fun views(context: Context, f: WidgetFace, compact: Boolean): RemoteViews {
            val v = RemoteViews(context.packageName, if (compact) R.layout.widget_compact else R.layout.widget_full)
            v.setTextViewText(R.id.widget_status, f.status)
            v.setTextColor(R.id.widget_status, if (f.locked) CRIMSON_TEXT else BONE)
            v.setTextViewText(R.id.widget_sessions, f.sessions)
            v.setTextViewText(R.id.widget_habits, f.habits)
            v.setTextViewText(R.id.widget_streak, f.streak)
            if (!compact) {
                v.setTextViewText(R.id.widget_task, f.task ?: context.getString(R.string.widget_no_task))
                v.setTextViewText(R.id.widget_task_time, f.taskTime.orEmpty())
                v.setViewVisibility(R.id.widget_task_time, if (f.taskTime == null) View.GONE else View.VISIBLE)
            }
            v.setContentDescription(
                android.R.id.background,
                "TikTok feed ${f.status}. Sessions left ${f.sessions}. Habits ${f.habits}. Streak ${f.streak}. " +
                    (f.task?.let { "Next: $it." } ?: "No open tasks."),
            )
            v.setOnClickPendingIntent(
                android.R.id.background,
                PendingIntent.getActivity(
                    context, MainActivity.TAB_HOME, MainActivity.intent(context, MainActivity.TAB_HOME),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            return v
        }
    }
}
