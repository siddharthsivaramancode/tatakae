package com.paths.tatakae.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import com.paths.tatakae.MainActivity
import com.paths.tatakae.R
import com.paths.tatakae.data.ScreenLog
import com.paths.tatakae.data.Stats
import com.paths.tatakae.data.Store
import com.paths.tatakae.data.WeekReview
import com.paths.tatakae.ui.span
import com.paths.tatakae.widget.TatakaeWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Background work for stats, the weekly review and the widget. */
object StatsJobs {
    private const val TAG = "StatsJobs"
    private const val CHANNEL = "review"
    private const val REVIEW_ID = 2
    const val ACTION_MIDNIGHT = "com.paths.tatakae.MIDNIGHT"
    const val ACTION_REVIEW = "com.paths.tatakae.REVIEW"
    const val ACTION_WIDGET = "com.paths.tatakae.WIDGET"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Call once from App.onCreate, after Store.init. */
    fun start(app: Application) {
        app.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Weekly review", NotificationManager.IMPORTANCE_DEFAULT))
        schedule(app)
        scope.launch {
            Store.state.map { TatakaeWidget.face(it, System.currentTimeMillis()) }.distinctUntilChanged()
                .collect { TatakaeWidget.update(app) }
        }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = log(app)
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    fun log(context: Context, done: () -> Unit = {}) {
        if (Store.state.value.paused) return done()
        scope.launch {
            try {
                ScreenLog.refresh(context)
            } catch (e: RuntimeException) {
                Log.e(TAG, "Screen time read failed", e)
            } finally {
                done()
            }
        }
    }

    fun schedule(context: Context) {
        val now = LocalDateTime.now()
        // No wakeup: a sleeping phone gets it when it next wakes, before anyone can see the widget.
        at(context, ACTION_MIDNIGHT, now.toLocalDate().plusDays(1).atStartOfDay().plusSeconds(2).millis(), wake = false)
        at(context, ACTION_REVIEW, nextReview(now).millis(), wake = true)
    }

    fun nextReview(now: LocalDateTime): LocalDateTime {
        val at = now.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).atTime(19, 0)
        return if (at.isAfter(now)) at else at.plusWeeks(1)
    }

    /** Redraws the widget when an open session runs out, since no state changes at that moment. */
    fun redrawAt(context: Context, time: Long) = at(context, ACTION_WIDGET, time, wake = false)

    private fun LocalDateTime.millis() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** USE_EXACT_ALARM covers Android 13 up. Android 12 falls back to inexact. */
    @SuppressLint("MissingPermission")
    private fun at(context: Context, action: String, time: Long, wake: Boolean) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, StatsReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
        when {
            wake && exact -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
            wake -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
            exact -> alarms.setExact(AlarmManager.RTC, time, intent)
            else -> alarms.set(AlarmManager.RTC, time, intent)
        }
    }

    fun summary(r: WeekReview): String = listOfNotNull(
        if (r.due > 0) "Habits ${r.kept} of ${r.due}." else null,
        r.trend.tiktok?.let { "TikTok ${span(it.toLong())} a day." },
        if (r.tasks > 0) "Tasks finished: ${r.tasks}." else null,
    ).joinToString(" ")

    fun notifyReview(context: Context) {
        if (Store.state.value.paused) return
        val review = Stats.review(Store.refresh(), LocalDate.now())
        val text = summary(review)
        if (text.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            context, MainActivity.TAB_STATS, MainActivity.intent(context, MainActivity.TAB_STATS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        context.getSystemService(NotificationManager::class.java).notify(
            REVIEW_ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFFC5A059.toInt())
                .setContentTitle("Weekly review")
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
    }
}

class StatsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val action = intent.action
        if (action == StatsJobs.ACTION_WIDGET) {
            Store.refresh()
            return TatakaeWidget.update(app)
        }
        // Midnight, review, and boot, clock or time zone changes.
        Store.refresh()
        StatsJobs.schedule(app)
        TatakaeWidget.update(app)
        val pending = goAsync()
        StatsJobs.log(app) {
            try {
                if (action == StatsJobs.ACTION_REVIEW) StatsJobs.notifyReview(app)
            } finally {
                pending.finish()
            }
        }
    }
}
