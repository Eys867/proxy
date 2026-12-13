package com.freedpi.proxy.service

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.freedpi.proxy.service.byedpi.AntiDpiPreset

/**
 * Entry point for the UI, the widget and the quick settings tile.
 * Everything goes through service intents, so no component needs a binding.
 */
object BypassController {

    private const val TAG = "BypassController"

    /** Null when the app already holds the VPN permission. */
    fun permissionIntent(context: Context): Intent? = android.net.VpnService.prepare(context)

    fun start(context: Context, mode: BypassMode) {
        if (mode == BypassMode.OFF) {
            stop(context)
            return
        }
        BypassStateStore.setMode(context, mode)
        val intent = Intent(context, BypassVpnService::class.java)
            .setAction(BypassActions.ACTION_START)
            .putExtra(BypassActions.EXTRA_MODE, mode.wire)
        send(context, intent)
    }

    fun stop(context: Context) = send(
        context,
        Intent(context, BypassVpnService::class.java).setAction(BypassActions.ACTION_STOP),
    )

    fun toggle(context: Context) = send(
        context,
        Intent(context, BypassVpnService::class.java).setAction(BypassActions.ACTION_TOGGLE),
    )

    /** Drops the current node and connects again. */
    fun reconnect(context: Context) {
        BypassStateStore.bumpReconnect(context)
        send(
            context,
            Intent(context, BypassVpnService::class.java).setAction(BypassActions.ACTION_RECONNECT),
        )
    }

    fun setMode(context: Context, mode: BypassMode) = send(
        context,
        Intent(context, BypassVpnService::class.java)
            .setAction(BypassActions.ACTION_SET_MODE)
            .putExtra(BypassActions.EXTRA_MODE, mode.wire),
    )

    fun setAntiDpiPreset(context: Context, preset: AntiDpiPreset) {
        BypassStateStore.setPreset(context, preset)
    }

    fun setDohServer(context: Context, url: String) {
        BypassStateStore.setDoh(context, url)
    }

    private fun send(context: Context, intent: Intent) {
        runCatching { ContextCompat.startForegroundService(context, intent) }
            .onFailure { Log.e(TAG, "cannot reach the service: ${it.message}") }
    }
}
