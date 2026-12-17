package com.snefee.tally.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.snefee.tally.MainActivity
import com.snefee.tally.R

// Remembers whether the user wants the VPN to be on, and posts the "VPN is off" reminder
// when it is off although it should not be (the system stopped it, another VPN took over,
// the phone restarted).
object VpnReminder {

    private const val PREFS_NAME = "vpn_intent"
    private const val KEY_WANTED = "wanted"
    private const val ALERT_CHANNEL_ID = "alerts"
    private const val NOTIFICATION_ID = 4

    // True from the moment the user starts the VPN until they stop it themselves.
    fun isWanted(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_WANTED, false)

    fun setWanted(context: Context, wanted: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_WANTED, wanted).apply()
    }

    fun post(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)

        // The same channel the limit alerts use. Creating it again changes nothing.
        manager.createNotificationChannel(
            NotificationChannel(
                ALERT_CHANNEL_ID,
                context.getString(R.string.channel_alerts_name),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )

        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = Notification.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_tally)
            .setContentTitle(context.getString(R.string.alert_vpn_off_title))
            .setContentText(context.getString(R.string.alert_vpn_off_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()

        manager.notify(NOTIFICATION_ID, notification)
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }
}