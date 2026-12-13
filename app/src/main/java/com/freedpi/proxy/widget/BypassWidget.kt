package com.freedpi.proxy.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.freedpi.proxy.service.BypassMode
import com.freedpi.proxy.service.BypassPhase
import com.freedpi.proxy.service.BypassState
import com.freedpi.proxy.service.BypassStateStore

/**
 * 3x1 dark widget: four mode buttons with an active colour, one status line and
 * a reconnect button. The state arrives from [BypassStateStore]; the service
 * broadcast triggers a rebind through [BypassStateReceiver].
 */
class BypassWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        BypassStateStore.initialize(context)
        val state = BypassStateStore.state.value
        provideContent { WidgetContent(state) }
    }
}

@Composable
private fun WidgetContent(state: BypassState) {
    Column(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(ColorProvider(Background))
            .cornerRadius(18.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = statusText(state),
                modifier = GlanceModifier.defaultWeight(),
                maxLines = 1,
                style = TextStyle(color = ColorProvider(TextColor), fontSize = 11.sp),
            )
            Box(
                modifier = GlanceModifier
                    .background(ColorProvider(Chip))
                    .cornerRadius(8.dp)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
                    .clickable(
                        actionRunCallback<WidgetModeAction>(
                            WidgetParameters.parameters(command = Command.RECONNECT),
                        )
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "⟳",
                    style = TextStyle(color = ColorProvider(Accent), fontSize = 13.sp),
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(7.dp))

        Row(modifier = GlanceModifier.fillMaxWidth()) {
            ModeChip("Free VPN", BypassMode.FREE_VPN, state, Green)
            Spacer(modifier = GlanceModifier.width(4.dp))
            ModeChip("Smart DNS", BypassMode.SMART_DNS, state, Blue)
            Spacer(modifier = GlanceModifier.width(4.dp))
            ModeChip("Anti-DPI", BypassMode.ANTI_DPI, state, Orange)
            Spacer(modifier = GlanceModifier.width(4.dp))
            ModeChip("OFF", BypassMode.OFF, state, Neutral)
        }
    }
}

@Composable
private fun RowScope.ModeChip(label: String, mode: BypassMode, state: BypassState, color: Color) {
    val active = if (mode == BypassMode.OFF) {
        !state.isActive
    } else {
        state.isActive && state.mode == mode
    }
    val command = if (mode == BypassMode.OFF) Command.STOP else Command.MODE

    Box(
        modifier = GlanceModifier
            .defaultWeight()
            .background(ColorProvider(if (active) color else Chip))
            .cornerRadius(9.dp)
            .padding(vertical = 6.dp)
            .clickable(
                actionRunCallback<WidgetModeAction>(
                    WidgetParameters.parameters(command = command, mode = mode.wire),
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            maxLines = 1,
            style = TextStyle(
                color = ColorProvider(if (active) Color.White else TextColor),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}

private fun statusText(state: BypassState): String {
    if (state.phase == BypassPhase.ERROR) {
        return "Ошибка: " + (state.error ?: "нет соединения")
    }
    val parts = mutableListOf(modeTitle(state.mode), phaseTitle(state.phase))
    state.latencyMs?.let { parts += "$it ms" }
    state.badge?.let { parts += it.name }
    return parts.joinToString(" · ")
}

internal fun modeTitle(mode: BypassMode): String = when (mode) {
    BypassMode.FREE_VPN -> "Free VPN"
    BypassMode.SMART_DNS -> "Smart DNS"
    BypassMode.ANTI_DPI -> "Anti-DPI"
    BypassMode.OFF -> "Выкл."
}

internal fun phaseTitle(phase: BypassPhase): String = when (phase) {
    BypassPhase.STARTING -> "подключение"
    BypassPhase.CONNECTED -> "включено"
    BypassPhase.STOPPING -> "отключение"
    BypassPhase.ERROR -> "ошибка"
    BypassPhase.IDLE -> "выкл."
}

private val Background = Color(0xFF14161A)
private val Chip = Color(0xFF2A2F38)
private val TextColor = Color(0xFFE6E8EB)
private val Accent = Color(0xFF7FD4FF)
private val Green = Color(0xFF2E9E4F)
private val Blue = Color(0xFF2F6FD0)
private val Orange = Color(0xFFE07020)
private val Neutral = Color(0xFF4A5059)
