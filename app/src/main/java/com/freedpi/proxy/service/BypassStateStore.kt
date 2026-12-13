package com.freedpi.proxy.service

import android.content.Context
import android.content.Intent
import com.freedpi.proxy.service.byedpi.AntiDpiPreset
import com.freedpi.proxy.service.dns.DohServers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/**
 * Single source of truth for the tunnel state.
 *
 * State lives in a [StateFlow] for the UI, in shared preferences for the next
 * process start, and in a package broadcast for the widget and the tile.
 *
 * DataStore is not used on purpose: adding it would mean a new dependency, and
 * this step must not change the dependency list.
 */
object BypassStateStore {

    private const val PREFS = "bypass_prefs"
    private const val KEY_MODE = "mode"
    private const val KEY_PRESET = "preset"
    private const val KEY_DOH = "doh"

    private val _state = MutableStateFlow(BypassState())
    val state: StateFlow<BypassState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    /** Reads the saved settings once per process. */
    @Synchronized
    fun initialize(context: Context) {
        if (loaded) return
        val prefs = prefs(context)
        val mode = BypassMode.fromWire(prefs.getString(KEY_MODE, null))
        val preset = AntiDpiPreset.fromWire(prefs.getString(KEY_PRESET, null))
        val doh = prefs.getString(KEY_DOH, null)
            ?.takeIf { DohServers.isUsable(it) }
            ?: DohServers.CLOUDFLARE
        _state.update { it.copy(mode = mode, preset = preset, dohUrl = doh) }
        loaded = true
    }

    /** Applies a change, then tells every listener about it. */
    fun update(context: Context, transform: (BypassState) -> BypassState) {
        val updated = _state.updateAndGet(transform)
        broadcast(context, updated)
    }

    fun setMode(context: Context, mode: BypassMode) {
        prefs(context).edit().putString(KEY_MODE, mode.wire).apply()
        update(context) { it.copy(mode = mode) }
    }

    fun setPreset(context: Context, preset: AntiDpiPreset) {
        prefs(context).edit().putString(KEY_PRESET, preset.wire).apply()
        update(context) { it.copy(preset = preset) }
    }

    fun setDoh(context: Context, url: String) {
        if (!DohServers.isUsable(url)) return
        prefs(context).edit().putString(KEY_DOH, url).apply()
        update(context) { it.copy(dohUrl = url) }
    }

    /** Marks a forced reconnect; the service performs the actual restart. */
    fun bumpReconnect(context: Context) {
        update(context) { it.copy(reconnectToken = it.reconnectToken + 1) }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun broadcast(context: Context, state: BypassState) {
        val intent = Intent(BypassActions.ACTION_STATE_CHANGED)
            .setPackage(context.packageName)
            .putExtra(BypassActions.EXTRA_MODE, state.mode.wire)
            .putExtra(BypassActions.EXTRA_PHASE, state.phase.name)
            .putExtra(BypassActions.EXTRA_BADGE, state.badge?.name)
            .putExtra(BypassActions.EXTRA_ERROR, state.error)
            .putExtra(BypassActions.EXTRA_DETAIL, state.detail)
            .putExtra(BypassActions.EXTRA_LATENCY, state.latencyMs ?: -1)
            .putExtra(BypassActions.EXTRA_RECONNECT_TOKEN, state.reconnectToken)
        runCatching { context.sendBroadcast(intent) }
    }
}
