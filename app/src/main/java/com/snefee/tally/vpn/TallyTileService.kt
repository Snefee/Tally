package com.snefee.tally.vpn

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.snefee.tally.MainActivity
import com.snefee.tally.R
import com.snefee.tally.data.EngineState
import com.snefee.tally.data.SettingsStore
import com.snefee.tally.data.UsageStore
import com.snefee.tally.util.Format
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

// Quick Settings tile: shows the share of the daily limit that is used, and opens the app.
class TallyTileService : TileService() {

    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()

        val usage = UsageStore.get(this).usage
        val settings = SettingsStore.get(this).settings
        val engine = EngineState.status

        val newScope = MainScope()
        scope = newScope
        newScope.launch {
            combine(usage, settings, engine) { u, s, e -> Triple(u, s, e) }.collect { (u, s, e) ->
                val tile = qsTile ?: return@collect

                val limit = s.limitBytes
                val left = (limit - u.totalBytes).coerceAtLeast(0L)
                val percent = if (limit > 0L) (u.totalBytes * 100L / limit).coerceAtMost(999L).toInt() else 0

                tile.label = getString(R.string.tile_label, percent)
                tile.subtitle = when {
                    !e.running -> getString(R.string.tile_vpn_off)
                    left <= 0L -> getString(R.string.tile_limit_reached)
                    else -> getString(R.string.tile_left, Format.bytes(left, s.binaryUnits))
                }
                tile.state = if (e.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.updateTile()
            }
        }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()

        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}