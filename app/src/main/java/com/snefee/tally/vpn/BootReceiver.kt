package com.snefee.tally.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.snefee.tally.data.SettingsStore

// After a restart the VPN is off. If it was on before and the user wants reminders, say so.
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        val remind = SettingsStore.get(context).settings.value.remindVpnOff
        if (remind && VpnReminder.isWanted(context)) VpnReminder.post(context)
    }
}