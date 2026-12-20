package com.snefee.tally.util

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

// Battery checks and shortcuts to the system screens. None of this needs a permission:
// the direct "ignore optimizations" dialog is restricted by Google Play, so we send the
// user to the screens instead.
object BatteryStatus {

    private const val PREFS = "app_state"
    private const val KEY_PROMPTED = "battery_prompt_shown"

    fun isUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    fun isPowerSaveOn(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isPowerSaveMode

    // The first-run dialog is shown once, and only while the app is still optimized.
    fun shouldPrompt(context: Context): Boolean {
        val prompted = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PROMPTED, false)
        return !prompted && !isUnrestricted(context)
    }

    fun markPrompted(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PROMPTED, true).apply()
    }

    // Calls onChange whenever Battery Saver is switched on or off. Returns a function that
    // stops listening.
    fun listenPowerSave(context: Context, onChange: () -> Unit): () -> Unit {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = onChange()
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        return { context.unregisterReceiver(receiver) }
    }

    // The app info page always lists Tally, with the Battery setting one tap away. The list
    // of all apps does not scroll to it, and Android has no supported way to do that.
    fun openOptimizationSettings(context: Context) {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(details)
        } catch (e: ActivityNotFoundException) {
            open(context, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }
    }

    fun openBatterySaverSettings(context: Context) = open(context, Settings.ACTION_BATTERY_SAVER_SETTINGS)

    private fun open(context: Context, action: String) {
        runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}