package com.freedpi.proxy.service

/**
 * Intent actions and extra keys for the service, the widget and the tile.
 * The widget and the tile send service intents, not binding calls, so they stay
 * independent of the service lifetime.
 */
object BypassActions {

    // Commands the service accepts.
    const val ACTION_START = "com.freedpi.proxy.action.START"
    const val ACTION_STOP = "com.freedpi.proxy.action.STOP"
    const val ACTION_TOGGLE = "com.freedpi.proxy.action.TOGGLE"
    const val ACTION_RECONNECT = "com.freedpi.proxy.action.RECONNECT"
    const val ACTION_SET_MODE = "com.freedpi.proxy.action.SET_MODE"

    // Broadcast the service sends after every state change.
    const val ACTION_STATE_CHANGED = "com.freedpi.proxy.action.STATE_CHANGED"

    const val EXTRA_MODE = "extra_mode"
    const val EXTRA_PHASE = "extra_phase"
    const val EXTRA_BADGE = "extra_badge"
    const val EXTRA_ERROR = "extra_error"
    const val EXTRA_DETAIL = "extra_detail"
    const val EXTRA_LATENCY = "extra_latency_ms"
    const val EXTRA_RECONNECT_TOKEN = "extra_reconnect_token"
}
