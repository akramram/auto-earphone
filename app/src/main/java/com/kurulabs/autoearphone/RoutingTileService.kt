package com.kurulabs.autoearphone

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings switch for routing. Opens the app when it cannot start from here. */
class RoutingTileService : TileService() {

    private var a2dp: A2dp? = null

    override fun onStartListening() {
        listening = this
        a2dp = A2dp(this, ::update)
        update()
    }

    override fun onStopListening() {
        listening = null
        a2dp?.close()
        a2dp = null
    }

    override fun onClick() {
        val intent = Intent(this, RoutingService::class.java)
        if (RoutingService.running) {
            stopService(intent)
        } else if (!bluetoothAllowed() || runCatching { startForegroundService(intent) }.isFailure) {
            open()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // the PendingIntent form needs API 34
    private fun open() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun update() {
        val tile = qsTile ?: return
        val screen = currentScreen(this, a2dp?.connected().orEmpty())
        tile.state = if (screen.on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.icon = Icon.createWithResource(this, R.drawable.ic_earphone)
        tile.label = getString(R.string.tile_label)
        tile.subtitle = screen.title(this)
        tile.updateTile()
    }

    companion object {
        private var listening: RoutingTileService? = null

        fun refresh() {
            listening?.update()
        }
    }
}
