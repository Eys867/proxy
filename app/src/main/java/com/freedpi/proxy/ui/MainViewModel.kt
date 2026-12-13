package com.freedpi.proxy.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.freedpi.proxy.core.NativeLibraries
import com.freedpi.proxy.data.db.AppDatabase
import com.freedpi.proxy.data.subscriptions.MirrorFetchResult
import com.freedpi.proxy.data.subscriptions.MirrorTester
import com.freedpi.proxy.data.subscriptions.SubscriptionManager
import com.freedpi.proxy.service.BypassController
import com.freedpi.proxy.service.BypassState
import com.freedpi.proxy.service.BypassStateStore
import com.freedpi.proxy.service.byedpi.AntiDpiPreset
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray

/** One subscription source, ready for the UI. */
data class SourceUi(
    val id: String,
    val name: String,
    val mirrors: List<String>,
    val raceEnabled: Boolean,
    val aliveNodes: Int,
    val lastSync: Long?,
)

/**
 * Screen state for [MainActivity]: tunnel state, subscription sources, mirror
 * probes and settings. All native calls go through [BypassController].
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application.applicationContext
    private val database = AppDatabase.get(app)
    private val manager = SubscriptionManager(
        sourceDao = database.subscriptionSourceDao(),
        mirrorDao = database.mirrorMetricDao(),
        nodeDao = database.proxyNodeDao(),
    )
    private val tester = MirrorTester()

    val state: StateFlow<BypassState> = BypassStateStore.state

    private val _diagnostics = MutableStateFlow<Map<String, Boolean>>(emptyMap())

    /** Which native cores are inside this APK right now; loaded off the main thread. */
    val diagnostics: StateFlow<Map<String, Boolean>> = _diagnostics.asStateFlow()

    val sources: StateFlow<List<SourceUi>> = combine(
        manager.observeSources(),
        database.proxyNodeDao().observeAlive(),
    ) { list, nodes ->
        val aliveBySource = nodes.groupingBy { it.sourceId }.eachCount()
        list.map { source ->
            SourceUi(
                id = source.id,
                name = source.name,
                mirrors = mirrorsOf(source.mirrorsJson),
                raceEnabled = source.raceEnabled,
                aliveNodes = aliveBySource[source.id] ?: 0,
                lastSync = source.lastSync,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _probes = MutableStateFlow<Map<String, MirrorTester.Probe>>(emptyMap())
    val probes: StateFlow<Map<String, MirrorTester.Probe>> = _probes.asStateFlow()

    private val _testing = MutableStateFlow<Set<String>>(emptySet())
    val testing: StateFlow<Set<String>> = _testing.asStateFlow()

    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy.asStateFlow()

    private val _messages = MutableStateFlow<Map<String, String>>(emptyMap())
    val messages: StateFlow<Map<String, String>> = _messages.asStateFlow()

    init {
        BypassStateStore.initialize(app)
        viewModelScope.launch(Dispatchers.IO) {
            _diagnostics.value = NativeLibraries.report()
        }
    }

    // ------------------------------------------------------------------ tunnel ---

    fun startMode(mode: com.freedpi.proxy.service.BypassMode) {
        if (mode == com.freedpi.proxy.service.BypassMode.OFF) stop() else BypassController.start(app, mode)
    }

    fun stop() = BypassController.stop(app)

    fun reconnect() = BypassController.reconnect(app)

    fun setPreset(preset: AntiDpiPreset) = BypassStateStore.setPreset(app, preset)

    fun setDoh(url: String) = BypassStateStore.setDoh(app, url)

    // ------------------------------------------------------------ subscriptions ---

    fun addSource(name: String, primaryUrl: String) {
        // Keyboards add spaces after dots; a pasted link must still stay one token.
        val primary = primaryUrl.filterNot { it.isWhitespace() }
        if (!primary.startsWith("http")) return
        val id = UUID.randomUUID().toString()
        val label = name.trim().ifBlank { primary.substringAfter("://").substringBefore("/") }
        viewModelScope.launch {
            manager.saveSource(id, label, listOf(primary), raceEnabled = true)
            val result = runCatching { manager.refresh(id) }.getOrNull()
            _messages.update { it + (id to describe(result)) }
        }
    }

    fun removeSource(id: String) {
        viewModelScope.launch { database.subscriptionSourceDao().delete(id) }
    }

    fun setRace(source: SourceUi, enabled: Boolean) {
        viewModelScope.launch { database.subscriptionSourceDao().setRaceEnabled(source.id, enabled) }
    }

    /** Saves the new mirror order; the first entry becomes the primary URL. */
    fun saveMirrors(source: SourceUi, mirrors: List<String>) {
        val clean = mirrors.map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) return
        viewModelScope.launch {
            manager.saveSource(source.id, source.name, clean, source.raceEnabled)
        }
    }

    fun refresh(source: SourceUi) {
        if (_busy.value.contains(source.id)) return
        _busy.update { it + source.id }
        viewModelScope.launch {
            val result = runCatching { manager.refresh(source.id) }.getOrNull()
            _messages.update { it + (source.id to describe(result)) }
            _busy.update { it - source.id }
        }
    }

    fun testMirror(url: String) {
        if (url.isBlank() || _testing.value.contains(url)) return
        _testing.update { it + url }
        viewModelScope.launch {
            val probe = tester.test(url)
            _probes.update { it + (url to probe) }
            _testing.update { it - url }
        }
    }

    // ---------------------------------------------------------------- helpers ---

    private fun describe(result: MirrorFetchResult?): String = when {
        result == null -> "Запрос не удался"
        result.errorSummary != null -> "Ошибка: ${result.errorSummary}"
        else -> buildString {
            append("Нод: ").append(result.nodes.size)
            append(" · ").append(result.sourceTag.name)
            if (result.isStale) append(" · устаревший кэш")
        }
    }

    private fun mirrorsOf(json: String): List<String> = runCatching {
        val array = JSONArray(json)
        (0 until array.length()).mapNotNull { index ->
            array.optString(index, "").takeIf { it.isNotBlank() }
        }
    }.getOrDefault(emptyList())
}
