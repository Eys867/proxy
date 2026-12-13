package com.freedpi.proxy.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.freedpi.proxy.R
import com.freedpi.proxy.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Quick settings tile, synced with [BypassStateStore].
 *
 * The tile never starts the tunnel without the VPN permission: in that case it
 * opens [MainActivity] with the mode the user asked for.
 */
class QuickTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        BypassStateStore.initialize(this)
        render(BypassStateStore.state.value)
        watcher?.cancel()
        watcher = scope.launch {
            BypassStateStore.state.collect { render(it) }
        }
    }

    override fun onStopListening() {
        watcher?.cancel()
        watcher = null
        super.onStopListening()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        BypassStateStore.initialize(this)
        render(BypassStateStore.state.value)
        runCatching {
            TileService.requestListeningState(this, ComponentName(this, QuickTileService::class.java))
        }
    }

    override fun onClick() {
        super.onClick()
        BypassStateStore.initialize(this)
        val state = BypassStateStore.state.value

        if (state.isActive) {
            BypassController.stop(this)
            return
        }

        val mode = state.mode.takeIf { it != BypassMode.OFF } ?: BypassMode.FREE_VPN
        if (BypassController.permissionIntent(this) != null) {
            openApp(mode)
        } else {
            BypassController.start(this, mode)
        }
    }

    private fun render(state: BypassState) {
        val tile = qsTile ?: return
        tile.state = when {
            state.phase == BypassPhase.ERROR -> Tile.STATE_UNAVAILABLE
            state.isActive -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = getString(R.string.tile_label)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle(state)
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification_vpn)
        tile.updateTile()
    }

    private fun subtitle(state: BypassState): String {
        if (state.phase == BypassPhase.ERROR) return state.error ?: "Ошибка"
        val parts = mutableListOf(modeLabel(state.mode), phaseLabel(state.phase))
        state.latencyMs?.let { parts += "$it ms" }
        state.badge?.let { parts += it.name }
        return parts.joinToString(" · ")
    }

    private fun modeLabel(mode: BypassMode): String = when (mode) {
        BypassMode.FREE_VPN -> "Free VPN"
        BypassMode.SMART_DNS -> "Smart DNS"
        BypassMode.ANTI_DPI -> "Anti-DPI"
        BypassMode.OFF -> "Выключено"
    }

    private fun phaseLabel(phase: BypassPhase): String = when (phase) {
        BypassPhase.STARTING -> "подключение"
        BypassPhase.CONNECTED -> "включено"
        BypassPhase.STOPPING -> "отключение"
        BypassPhase.ERROR -> "ошибка"
        BypassPhase.IDLE -> "выключено"
    }

    private fun openApp(mode: BypassMode) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_TARGET_MODE, mode.wire)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private companion object {
        const val REQUEST_CODE = 10
    }
}
