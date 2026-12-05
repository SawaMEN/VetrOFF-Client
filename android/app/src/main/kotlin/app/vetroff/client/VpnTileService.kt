package app.vetroff.client

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.vetroff.client.core.ConnectionStatus

class VpnTileService : TileService() {
    private var observing = false
    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updateTile()
    }

    override fun onStartListening() {
        super.onStartListening()
        if (!observing) {
            val filter = IntentFilter(TunnelService.STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(changes, filter, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(changes, filter)
            observing = true
        }
        updateTile()
    }

    override fun onStopListening() {
        stopObserving()
        super.onStopListening()
    }

    override fun onDestroy() {
        stopObserving()
        super.onDestroy()
    }

    private fun stopObserving() {
        if (observing) {
            unregisterReceiver(changes)
            observing = false
        }
    }

    private fun updateTile() {
        TunnelClient.refresh(this)
        val state = TunnelClient.status
        qsTile?.apply {
            label = "VetrOFF VPN"
            this.state = when (state) {
                ConnectionStatus.STARTING, ConnectionStatus.READY -> Tile.STATE_ACTIVE
                ConnectionStatus.STOPPING -> Tile.STATE_UNAVAILABLE
                else -> Tile.STATE_INACTIVE
            }
            subtitle = when (state) {
                ConnectionStatus.IDLE -> "Отключён"
                ConnectionStatus.STARTING -> "Подключение…"
                ConnectionStatus.READY -> "Подключён"
                ConnectionStatus.STOPPING -> "Отключение…"
                ConnectionStatus.FAILED -> "Ошибка"
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        TunnelClient.refresh(this)
        val action = when (TunnelClient.status) {
            ConnectionStatus.IDLE, ConnectionStatus.FAILED -> QuickVpnActivity.CONNECT
            ConnectionStatus.STARTING, ConnectionStatus.READY -> QuickVpnActivity.DISCONNECT
            ConnectionStatus.STOPPING -> return
        }
        if (isLocked) unlockAndRun { launch(action) } else launch(action)
    }

    @Suppress("DEPRECATION")
    private fun launch(action: String) {
        val intent = Intent(this, QuickVpnActivity::class.java).setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pending = PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT)
            startActivityAndCollapse(pending)
        } else {
            startActivityAndCollapse(intent)
        }
    }
}
