package com.freedpi.proxy.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.freedpi.proxy.service.BypassState
import com.freedpi.proxy.service.byedpi.AntiDpiPreset
import com.freedpi.proxy.service.dns.DohServers

/** Settings tab: Anti-DPI preset and the DoH server used by DNS modes. */
@Composable
fun SettingsScreen(
    state: BypassState,
    onPreset: (AntiDpiPreset) -> Unit,
    onDoh: (String) -> Unit,
) {
    var customDoh by remember(state.dohUrl) {
        mutableStateOf(if (state.dohUrl in DohServers.presets) "" else state.dohUrl)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Пресет Anti-DPI", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Аргументы для нативного ByeDPI. Чем сильнее пресет, тем агрессивнее обход.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AntiDpiPreset.entries.forEach { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPreset(preset) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = state.preset == preset,
                                onClick = { onPreset(preset) },
                            )
                            Column {
                                Text(preset.title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    text = describePreset(preset),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("DoH-сервер", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Используется в режимах Smart DNS и Anti-DPI.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    DohServers.presets.forEach { url ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onDoh(url) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = state.dohUrl == url, onClick = { onDoh(url) })
                            Text(url, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = customDoh,
                            onValueChange = { customDoh = it },
                            label = { Text("Свой DoH URL") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { onDoh(customDoh.trim()) },
                            enabled = customDoh.trim().startsWith("https://"),
                        ) { Text("Применить") }
                    }
                }
            }
        }
    }
}

private fun describePreset(preset: AntiDpiPreset): String = when (preset) {
    AntiDpiPreset.LIGHT -> "Мягкий режим, минимум изменений в пакетах"
    AntiDpiPreset.MEDIUM -> "Баланс скорости и обхода"
    AntiDpiPreset.STRONG -> "Максимальный обход, возможны задержки"
}
