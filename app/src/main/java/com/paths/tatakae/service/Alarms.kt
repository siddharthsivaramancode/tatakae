package com.paths.tatakae.service

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.paths.tatakae.MainActivity
import com.paths.tatakae.R
import com.paths.tatakae.data.Habit
import com.paths.tatakae.data.Store
import java.time.LocalDateTime
import java.time.ZoneId

object Alarms {
    private const val REMINDERS = "reminders"
    private const val FOCUS = "focus"
    const val ACTION_REMIND = "com.paths.tatakae.REMIND"
    const val ACTION_FOCUS = "com.paths.tatakae.FOCUS"

    fun createChannels(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(REMINDERS, "Habit reminders", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(FOCUS, "Focus timer", NotificationManager.IMPORTANCE_HIGH),
            )
        )
    }

    fun scheduleAll(context: Context) {
        Store.state.value.habits.forEach { scheduleReminder(context, it) }
        scheduleFocus(context)
    }

    fun scheduleReminder(context: Context, habit: Habit) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = pending(context, ACTION_REMIND, habit.id)
        val minute = habit.reminder
        if (minute == null || habit.days.isEmpty()) return alarms.cancel(intent)
        alarms.wake(next(LocalDateTime.now(), minute, habit.days), intent)
    }

    fun cancelReminder(context: Context, id: String) =
        context.getSystemService(AlarmManager::class.java).cancel(pending(context, ACTION_REMIND, id))

    fun scheduleFocus(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = pending(context, ACTION_FOCUS, "timer")
        val end = Store.state.value.focus.endsAt ?: return alarms.cancel(intent)
        alarms.wake(end, intent)
    }

    /** USE_EXACT_ALARM only exists from Android 13. Android 12 falls back to an inexact alarm. */
    private fun AlarmManager.wake(at: Long, intent: PendingIntent) {
        if (Build.VERSION.SDK_INT < 31 || canScheduleExactAlarms()) {
            setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        } else {
            setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    private fun next(now: LocalDateTime, minute: Int, days: Set<Int>): Long =
        (0L..7L).map { now.toLocalDate().plusDays(it).atTime(minute / 60, minute % 60) }
            .first { it.isAfter(now) && it.dayOfWeek.value in days }
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun pending(context: Context, action: String, key: String) = PendingIntent.getBroadcast(
        context, 0,
        // The data URI keeps each habit's PendingIntent distinct.
        Intent(context, AlarmReceiver::class.java).setAction(action).setData(Uri.fromParts("tatakae", key, null)),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun notifyReminder(context: Context, habit: Habit) =
        post(context, REMINDERS, habit.id.hashCode(), habit.title, "Keep moving forward.", MainActivity.TAB_HABITS)

    fun notifyFocusDone(context: Context) =
        post(context, FOCUS, 1, "Focus block complete", "Deep Work is checked off.", MainActivity.TAB_HOME)

    private fun post(context: Context, channel: String, id: Int, title: String, text: String, tab: Int) {
        if (Store.state.value.paused) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            context, tab, MainActivity.intent(context, tab),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        context.getSystemService(NotificationManager::class.java).notify(
            id,
            Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFFC5A059.toInt())
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.data?.schemeSpecificPart
        when (intent.action) {
            Alarms.ACTION_REMIND -> {
                val state = Store.refresh()
                val habit = state.habits.firstOrNull { it.id == key } ?: return
                if (habit in state.dueToday && habit.id !in state.doneIds) Alarms.notifyReminder(context, habit)
                Alarms.scheduleReminder(context, habit)
            }
            // The app may already have settled the block by now, so only check that none is still running.
            Alarms.ACTION_FOCUS -> if (!Store.refresh().focus.running) Alarms.notifyFocusDone(context)
            // Boot, clock change, time zone change, app update.
            else -> {
                Store.refresh()
                Alarms.scheduleAll(context)
            }
        }
    }
}
