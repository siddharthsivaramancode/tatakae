package com.paths.tatakae.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.telecom.TelecomManager
import androidx.core.graphics.drawable.toBitmap
import com.paths.tatakae.service.TIKTOK

data class InstalledApp(val pkg: String, val label: String, val icon: Bitmap)

object Apps {
    /** Apps that must never be covered: this one, the launcher, the dialer, Settings, and TikTok, whose DMs stay open. */
    fun exempt(context: Context): Set<String> {
        val pm = context.packageManager
        val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }
        val dialer = context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        return (homes + listOfNotNull(dialer, context.packageName, TIKTOK, "com.android.settings", "com.android.systemui")).toSet()
    }

    fun installed(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        val skip = exempt(context)
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName !in skip }
            .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm).toBitmap(96, 96)) }
            .sortedBy { it.label.lowercase() }
    }

    fun label(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}
