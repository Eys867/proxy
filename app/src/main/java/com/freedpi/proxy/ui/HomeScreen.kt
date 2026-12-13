package com.freedpi.proxy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.freedpi.proxy.core.NativeLibraries
import com.freedpi.proxy.service.BypassBadge
import com.freedpi.proxy.service.BypassMode
import com.freedpi.proxy.service.BypassPhase
import com.freedpi.proxy.service.BypassState

/** Status tab: current mode, quick mode buttons and the stub warning. */
@Composable
fun HomeScreen(
    state: BypassState,
    diagnostics: Map<String, Boolean>,
    onMode: (BypassMode) -> Unit,
    onReconnect: () -> Unit,
    onStop: () -> Unit,
) {
    val missing = diagnostics.filterValues { !it }.keys

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { StatusCard(state) }
        item { ModeButtons(state, onMode) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onReconnect, modifier = Modifier.weight(1f)) {
                    Text("Переподключить")
                }
                OutlinedButton(onClick = onStop, modifier = Modifier.weight(1f)) {
                    Text("Выключить")
                }
            }
        }
        if (missing.isNotEmpty()) {
            item { StubWarning(missing) }
        }
        item {
            Text(
                text = "Если режим не запускается, проверьте разрешение VPN и подписку.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatusCard(state: BypassState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(modeTitle(state.mode), style = MaterialTheme.typography.headlineSmall)
                state.badge?.let { BadgeChip(it) }
            }
            Text(phaseTitle(state), style = MaterialTheme.typography.bodyMedium)
            state.latencyMs?.let {
                Text("Задержка: $it мс", style = MaterialTheme.typography.bodyMedium)
            }
            state.detail?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.error?.let {
                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun BadgeChip(badge: BypassBadge) {
    val color = when (badge) {
        BypassBadge.CDN -> MaterialTheme.colorScheme.secondary
        BypassBadge.RAW -> MaterialTheme.colorScheme.primary
        BypassBadge.CACHE -> MaterialTheme.colorScheme.onSurfaceVariant
        BypassBadge.STALE -> MaterialTheme.colorScheme.error
    }
    Text(text = badge.name, style = MaterialTheme.typography.labelLarge, color = color)
}

@Composable
private fun ModeButtons(state: BypassState, onMode: (BypassMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeButton("Free VPN", BypassMode.FREE_VPN, state, onMode, Modifier.weight(1f))
            ModeButton("Smart DNS", BypassMode.SMART_DNS, state, onMode, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeButton("Anti-DPI", BypassMode.ANTI_DPI, state, onMode, Modifier.weight(1f))
            ModeButton("OFF", BypassMode.OFF, state, onMode, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ModeButton(
    label: String,
    mode: BypassMode,
    state: BypassState,
    onMode: (BypassMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = if (mode == BypassMode.OFF) !state.isActive else state.isActive && state.mode == mode
    if (active) {
        Button(onClick = { onMode(mode) }, modifier = modifier) { Text(label) }
    } else {
        OutlinedButton(onClick = { onMode(mode) }, modifier = modifier) { Text(label) }
    }
}

@Composable
private fun StubWarning(missing: Set<String>) {
    val names = mutableListOf<String>()
    if (NativeLibraries.LIBBOX in missing || NativeLibraries.LIBV2RAY in missing) {
        names += "libbox.aar / libv2ray.aar"
    }
    if (NativeLibraries.BYEDPI in missing) {
        names += "libbyedpi.so"
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Нет нативных ядер", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Не найдены: ${names.joinToString(", ")}. Free VPN и Anti-DPI работают в режиме заглушки: " +
                    "соединение показывается, но трафик не идёт через туннель.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal fun modeTitle(mode: BypassMode): String = when (mode) {
    BypassMode.FREE_VPN -> "Free VPN"
    BypassMode.SMART_DNS -> "Smart DNS"
    BypassMode.ANTI_DPI -> "Anti-DPI"
    BypassMode.OFF -> "Выключено"
}

internal fun phaseTitle(state: BypassState): String = when (state.phase) {
    BypassPhase.STARTING -> "Подключение…"
    BypassPhase.CONNECTED -> "Подключено"
    BypassPhase.STOPPING -> "Отключение…"
    BypassPhase.ERROR -> "Ошибка"
    BypassPhase.IDLE -> "Выключено"
}
