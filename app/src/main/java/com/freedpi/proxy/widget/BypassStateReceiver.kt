package com.freedpi.proxy.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.updateAll
import com.freedpi.proxy.service.BypassActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Rebinds the widget when the tunnel state changes.
 *
 * Latency ticks are frequent, so the receiver skips updates that change nothing
 * but the number and arrive sooner than [MIN_INTERVAL_MS].
 */
class BypassStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != BypassActions.ACTION_STATE_CHANGED) return

        val signature = buildString {
            append(intent.getStringExtra(BypassActions.EXTRA_MODE))
            append('|').append(intent.getStringExtra(BypassActions.EXTRA_PHASE))
            append('|').append(intent.getStringExtra(BypassActions.EXTRA_BADGE))
            append('|').append(intent.getStringExtra(BypassActions.EXTRA_ERROR))
            append('|').append(intent.getStringExtra(BypassActions.EXTRA_DETAIL))
        }
        val now = System.currentTimeMillis()
        if (signature == lastSignature && now - lastUpdateAt < MIN_INTERVAL_MS) return

        lastSignature = signature
        lastUpdateAt = now

        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                BypassWidget().updateAll(appContext)
            } catch (error: Throwable) {
                // A removed widget or a stopped host must not crash the receiver.
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val MIN_INTERVAL_MS = 1_500L

        @Volatile
        var lastSignature: String = ""

        @Volatile
        var lastUpdateAt: Long = 0L
    }
}
