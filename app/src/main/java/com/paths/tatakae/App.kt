package com.paths.tatakae

import android.app.Application
import android.app.NotificationManager
import com.paths.tatakae.data.Store
import com.paths.tatakae.service.Alarms
import com.paths.tatakae.service.StatsJobs
import com.paths.tatakae.service.TaskAlarms
import com.paths.tatakae.service.importPending
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        importPending(this)
        Alarms.createChannels(this)
        Alarms.scheduleAll(this)
        TaskAlarms.start(this)
        StatsJobs.start(this)
        MainScope().launch {
            Store.state.map { it.paused }.distinctUntilChanged().drop(1).collect { paused ->
                if (paused) {
                    getSystemService(NotificationManager::class.java).cancelAll()
                    Alarms.scheduleFocus(this@App)
                } else {
                    importPending(this@App)
                    Alarms.scheduleAll(this@App)
                }
            }
        }
    }
}
