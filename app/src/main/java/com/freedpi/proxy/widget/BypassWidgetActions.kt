package com.freedpi.proxy.widget

import android.content.Context
import android.content.Intent
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import com.freedpi.proxy.service.BypassController
import com.freedpi.proxy.service.BypassMode
import com.freedpi.proxy.ui.MainActivity

/** Commands the widget buttons send. */
object Command {
    const val MODE = "mode"
    const val STOP = "stop"
    const val RECONNECT = "reconnect"
}

/** Action parameters of the widget buttons. */
object WidgetParameters {
    val MODE = ActionParameters.Key<String>("widget_mode")
    val COMMAND = ActionParameters.Key<String>("widget_command")

    fun parameters(command: String, mode: String? = null): ActionParameters =
        if (mode == null) {
            actionParametersOf(COMMAND to command)
        } else {
            actionParametersOf(COMMAND to command, MODE to mode)
        }
}

/**
 * Handles every widget click.
 *
 * A missing VPN permission is not an error here: the app opens on the status tab
 * with the requested mode, and the user grants the permission there.
 */
class WidgetModeAction : ActionCallback {

    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val command = parameters[WidgetParameters.COMMAND]
        val mode = parameters[WidgetParameters.MODE]?.let(BypassMode::fromWire)

        when {
            command == Command.RECONNECT -> BypassController.reconnect(context)
            command == Command.STOP -> BypassController.stop(context)
            mode == null || mode == BypassMode.OFF -> BypassController.stop(context)
            BypassController.permissionIntent(context) != null -> openApp(context, mode)
            else -> BypassController.start(context, mode)
        }
        runCatching { BypassWidget().updateAll(context) }
    }

    private fun openApp(context: Context, mode: BypassMode) {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(context, MainActivity::class.java)
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        launch.putExtra(MainActivity.EXTRA_TARGET_MODE, mode.wire)
        runCatching { context.startActivity(launch) }
    }
}
