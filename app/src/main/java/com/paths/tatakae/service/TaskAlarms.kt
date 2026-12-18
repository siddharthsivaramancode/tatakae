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
import com.paths.tatakae.data.PlanLogic
import com.paths.tatakae.data.Store
import com.paths.tatakae.data.Task
import com.paths.tatakae.ui.span
import com.paths.tatakae.ui.timeOfDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

object TaskAlarms {
    private const val TASKS = "tasks"
    private const val EVENING = "evening"
    const val ACTION_TASK = "com.paths.tatakae.TASK"
    const val ACTION_EVENING = "com.paths.tatakae.EVENING"
    const val EVENING_HOUR = 21

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var scheduled = emptySet<String>()

    /** Call once from App, after Store.init. Follows the task list, so every writer gets its alarms updated. */
    fun start(context: Context) {
        val app = context.applicationContext
        app.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(TASKS, "Task reminders", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(EVENING, "Evening check-in", NotificationManager.IMPORTANCE_DEFAULT),
            )
        )
        scheduleEvening(app)
        scope.launch { Store.state.map { it.tasks }.distinctUntilChanged().collect { scheduleTasks(app) } }
    }

    fun scheduleAll(context: Context) {
        scheduleTasks(context)
        scheduleEvening(context)
    }

    @Synchronized
    private fun scheduleTasks(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val now = LocalDateTime.now()
        val due = Store.state.value.tasks.mapNotNull { t -> PlanLogic.reminderAt(t, now)?.let { t.id to it } }.toMap()
        (scheduled - due.keys).forEach { alarms.cancel(pending(context, ACTION_TASK, it)) }
        due.forEach { (id, at) -> alarms.wake(at, pending(context, ACTION_TASK, id)) }
        scheduled = due.keys
    }

    private fun scheduleEvening(context: Context) {
        val now = LocalDateTime.now()
        val today = now.toLocalDate().atTime(EVENING_HOUR, 0)
        context.getSystemService(AlarmManager::class.java)
            .wake(if (today.isAfter(now)) today else today.plusDays(1), pending(context, ACTION_EVENING, "evening"))
    }

    /** USE_EXACT_ALARM only exists from Android 13. Android 12 falls back to an inexact alarm. */
    private fun AlarmManager.wake(time: LocalDateTime, intent: PendingIntent) {
        val at = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (Build.VERSION.SDK_INT < 31 || canScheduleExactAlarms()) {
            setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        } else {
            setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    private fun pending(context: Context, action: String, key: String) = PendingIntent.getBroadcast(
        context, 0,
        // The data URI keeps each task's PendingIntent distinct.
        Intent(context, TaskAlarmReceiver::class.java).setAction(action).setData(Uri.fromParts("tatakae", key, null)),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun notifyTask(context: Context, task: Task) =
        post(context, TASKS, task.id, task.title, listOfNotNull(task.start?.let(::timeOfDay), span(task.minutes.toLong())).joinToString("  ·  "))

    fun notifyEvening(context: Context, summary: String) = post(context, EVENING, "evening", "Evening check-in", summary)

    private fun post(context: Context, channel: String, tag: String, title: String, text: String) {
        if (Store.state.value.paused) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            context, MainActivity.TAB_PLAN, MainActivity.intent(context, MainActivity.TAB_PLAN),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Tagged by task id, so these can never replace a habit or focus notification.
        context.getSystemService(NotificationManager::class.java).notify(
            tag, 0,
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

class TaskAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val state = Store.refresh()
        val now = LocalDateTime.now()
        when (intent.action) {
            TaskAlarms.ACTION_TASK -> state.tasks.firstOrNull { it.id == intent.data?.schemeSpecificPart }
                ?.takeIf { PlanLogic.shouldRemind(it, now) }?.let { TaskAlarms.notifyTask(context, it) }
            // An alarm delivered after midnight would describe the wrong day.
            TaskAlarms.ACTION_EVENING -> if (now.hour >= TaskAlarms.EVENING_HOUR) {
                PlanLogic.eveningSummary(state)?.let { TaskAlarms.notifyEvening(context, it) }
            }
        }
        // Also the whole job for boot, clock change, time zone change and app update.
        TaskAlarms.scheduleAll(context)
    }
}
