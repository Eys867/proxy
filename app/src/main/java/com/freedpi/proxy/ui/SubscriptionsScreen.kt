package com.freedpi.proxy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.freedpi.proxy.data.subscriptions.MirrorTester

/**
 * Subscriptions tab: sources, mirror order, race toggle and a per-mirror test.
 * The first mirror is the primary URL, so its order matters.
 */
@Composable
fun SubscriptionsScreen(
    sources: List<SourceUi>,
    probes: Map<String, MirrorTester.Probe>,
    testing: Set<String>,
    busy: Set<String>,
    messages: Map<String, String>,
    onAddSource: (String, String) -> Unit,
    onRemove: (String) -> Unit,
    onRace: (SourceUi, Boolean) -> Unit,
    onMirrors: (SourceUi, List<String>) -> Unit,
    onRefresh: (SourceUi) -> Unit,
    onTest: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { AddSourceCard(onAdd = onAddSource) }
        if (sources.isEmpty()) {
            item {
                Text(
                    text = "Источников нет. Добавьте ссылку на подписку.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(sources, key = { it.id }) { source ->
            SourceCard(
                source = source,
                probes = probes,
                testing = testing,
                busy = busy.contains(source.id),
                message = messages[source.id],
                onRemove = { onRemove(source.id) },
                onRace = { enabled -> onRace(source, enabled) },
                onMirrors = { mirrors -> onMirrors(source, mirrors) },
                onRefresh = { onRefresh(source) },
                onTest = onTest,
            )
        }
    }
}

@Composable
private fun AddSourceCard(onAdd: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Новый источник", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Название") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Ссылка на подписку") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.End) {
                TextButton(
                    onClick = {
                        if (url.trim().startsWith("http")) {
                            onAdd(name, url)
                            name = ""
                            url = ""
                        }
                    },
                ) { Text("Добавить") }
            }
        }
    }
}

@Composable
private fun SourceCard(
    source: SourceUi,
    probes: Map<String, MirrorTester.Probe>,
    testing: Set<String>,
    busy: Boolean,
    message: String?,
    onRemove: () -> Unit,
    onRace: (Boolean) -> Unit,
    onMirrors: (List<String>) -> Unit,
    onRefresh: () -> Unit,
    onTest: (String) -> Unit,
) {
    var newMirror by remember(source.id) { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(source.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${source.aliveNodes} живых нод · ${source.mirrors.size} зеркал",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onRemove) { Text("Удалить") }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Гонка зеркал",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = source.raceEnabled, onCheckedChange = onRace)
            }

            source.mirrors.forEachIndexed { index, url ->
                MirrorRow(
                    index = index,
                    url = url,
                    probe = probes[url],
                    testing = testing.contains(url),
                    canMoveUp = index > 0,
                    canMoveDown = index < source.mirrors.lastIndex,
                    canDelete = source.mirrors.size > 1,
                    onTest = { onTest(url) },
                    onMoveUp = { onMirrors(move(source.mirrors, index, index - 1)) },
                    onMoveDown = { onMirrors(move(source.mirrors, index, index + 1)) },
                    onDelete = { onMirrors(source.mirrors.filterIndexed { i, _ -> i != index }) },
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newMirror,
                    onValueChange = { newMirror = it },
                    label = { Text("Добавить зеркало") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        val clean = newMirror.trim()
                        if (clean.startsWith("http")) {
                            onMirrors(source.mirrors + clean)
                            newMirror = ""
                        }
                    },
                ) { Text("+") }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = message ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRefresh, enabled = !busy) {
                    Text(if (busy) "Обновление…" else "Обновить")
                }
            }
        }
    }
}

@Composable
private fun MirrorRow(
    index: Int,
    url: String,
    probe: MirrorTester.Probe?,
    testing: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canDelete: Boolean,
    onTest: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${index + 1}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = url,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(start = 4.dp),
                maxLines = 2,
            )
            TextButton(onClick = onTest, enabled = !testing) {
                Text(if (testing) "…" else "Тест")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    testing -> "Проверка…"
                    probe == null -> ""
                    probe.ok -> "OK · ${probe.nodes} нод · ${probe.latencyMs} мс"
                    else -> "Отказ: ${probe.message ?: "нет данных"}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (probe != null && probe.ok) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onMoveUp, enabled = canMoveUp) { Text("↑") }
            TextButton(onClick = onMoveDown, enabled = canMoveDown) { Text("↓") }
            TextButton(onClick = onDelete, enabled = canDelete) { Text("✕") }
        }
    }
}

private fun move(list: List<String>, from: Int, to: Int): List<String> {
    if (from !in list.indices || to !in list.indices) return list
    val mutable = list.toMutableList()
    val item = mutable.removeAt(from)
    mutable.add(to, item)
    return mutable
}
