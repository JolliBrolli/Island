package com.sameerasw.island.utils

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

// Without Essentials the banner can still be turned off once WRITE_SECURE_SETTINGS is granted over ADB.
// The system setting outlives this process, so a marker is saved first and the next start can undo it.
object HeadsUpSetting {
    private const val KEY = "heads_up_notifications_enabled"
    private const val MARKER = "suppressed"

    fun canWrite(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun suppress(context: Context) {
        val resolver = context.contentResolver
        // Already off means the user did that, so it isn't ours to turn back on
        if (!canWrite(context) || Settings.Global.getInt(resolver, KEY, 1) == 0) return
        if (marker(context).edit().putBoolean(MARKER, true).commit()) Settings.Global.putInt(resolver, KEY, 0)
    }

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun restore(context: Context) {
        if (!canWrite(context) || !marker(context).getBoolean(MARKER, false)) return
        Settings.Global.putInt(context.contentResolver, KEY, 1)
        marker(context).edit().putBoolean(MARKER, false).commit()
    }

    private fun marker(context: Context) = context.getSharedPreferences("heads_up_guard", Context.MODE_PRIVATE)
}
