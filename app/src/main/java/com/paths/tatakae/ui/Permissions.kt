package com.paths.tatakae.ui

import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.provider.Settings
import com.paths.tatakae.service.ShieldService

object Permissions {
    fun accessibility(context: Context): Boolean {
        val mine = ComponentName(context, ShieldService::class.java)
        val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return on.split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    fun usage(context: Context): Boolean =
        context.getSystemService(AppOpsManager::class.java).checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
        ) == AppOpsManager.MODE_ALLOWED

    fun overlay(context: Context) = Settings.canDrawOverlays(context)

    fun openAccessibility(context: Context) = open(context, Settings.ACTION_ACCESSIBILITY_SETTINGS)
    fun openUsage(context: Context) = open(context, Settings.ACTION_USAGE_ACCESS_SETTINGS)
    fun openOverlay(context: Context) = open(context, Settings.ACTION_MANAGE_OVERLAY_PERMISSION)

    /** Goes to this app's own row when the system supports it, otherwise to the full list. */
    private fun open(context: Context, action: String) {
        val direct = Intent(action, Uri.fromParts("package", context.packageName, null))
        try {
            context.startActivity(direct)
        } catch (e: ActivityNotFoundException) {
            context.startActivity(Intent(action))
        }
    }
}
