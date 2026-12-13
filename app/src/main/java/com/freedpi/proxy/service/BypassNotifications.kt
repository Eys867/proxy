package com.freedpi.proxy.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.freedpi.proxy.R

/**
 * Notification channel and the ongoing notification of the tunnel.
 * Low importance: the notification must inform, never beep.
 */
class BypassNotifications(private val context: Context) {

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_desc)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
    }

    fun build(state: BypassState): Notification {
        val title = context.getString(R.string.app_name) + " · " +
            context.getString(modeLabel(state.mode))

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_vpn)
            .setContentTitle(title)
            .setContentText(statusText(state))
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText(state)))
            .setOngoing(state.phase != BypassPhase.ERROR)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentIntent())
            .addAction(0, context.getString(R.string.notif_action_reconnect), serviceIntent(BypassActions.ACTION_RECONNECT, RECONNECT_REQUEST))
            .addAction(0, context.getString(R.string.notif_action_stop), serviceIntent(BypassActions.ACTION_STOP, STOP_REQUEST))
            .build()
    }

    private fun statusText(state: BypassState): String {
        if (state.phase == BypassPhase.ERROR) {
            return state.error ?: context.getString(R.string.phase_error)
        }
        val parts = mutableListOf<String>()
        parts += when (state.phase) {
            BypassPhase.STARTING -> context.getString(R.string.phase_connecting)
            BypassPhase.CONNECTED -> context.getString(R.string.phase_connected)
            BypassPhase.STOPPING -> context.getString(R.string.phase_stopping)
            else -> context.getString(R.string.phase_off)
        }
        state.latencyMs?.let { parts += "$it ms" }
        state.badge?.let { parts += context.getString(badgeLabel(it)) }
        state.detail?.let { parts += it }
        return parts.joinToString(" · ")
    }

    private fun modeLabel(mode: BypassMode): Int = when (mode) {
        BypassMode.FREE_VPN -> R.string.mode_free_vpn
        BypassMode.SMART_DNS -> R.string.mode_smart_dns
        BypassMode.ANTI_DPI -> R.string.mode_anti_dpi
        BypassMode.OFF -> R.string.mode_off
    }

    private fun badgeLabel(badge: BypassBadge): Int = when (badge) {
        BypassBadge.CDN -> R.string.badge_cdn
        BypassBadge.RAW -> R.string.badge_raw
        BypassBadge.CACHE -> R.string.badge_cache
        BypassBadge.STALE -> R.string.badge_stale
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, BypassVpnService::class.java).setAction(action)
        return PendingIntent.getService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun contentIntent(): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: return null
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            context,
            CONTENT_REQUEST,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_ID = "bypass_tunnel"

        private const val CONTENT_REQUEST = 1
        private const val RECONNECT_REQUEST = 2
        private const val STOP_REQUEST = 3
    }
}
