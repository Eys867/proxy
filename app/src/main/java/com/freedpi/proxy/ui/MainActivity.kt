package com.freedpi.proxy.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.freedpi.proxy.service.BypassController
import com.freedpi.proxy.service.BypassMode
import com.freedpi.proxy.service.BypassStateStore
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Single activity. Hosts three tabs: status, subscriptions and settings.
 *
 * A mode can arrive from the widget or the quick tile via [EXTRA_TARGET_MODE].
 * The activity is `singleTop`, so a second request arrives in [onNewIntent] and
 * does not restart the screen.
 */
class MainActivity : ComponentActivity() {

    /** Mode the user asked for outside the app; consumed once by the UI. */
    private val requestedMode = MutableStateFlow<BypassMode?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BypassStateStore.initialize(this)
        requestedMode.value = readTargetMode(intent)

        setContent {
            FreeDpiTheme {
                val target by requestedMode.collectAsState()
                MainScreen(
                    initialMode = target,
                    onTargetConsumed = { requestedMode.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readTargetMode(intent)?.let { requestedMode.value = it }
    }

    private fun readTargetMode(intent: Intent?): BypassMode? =
        intent?.getStringExtra(EXTRA_TARGET_MODE)
            ?.let(BypassMode::fromWire)
            ?.takeIf { it != BypassMode.OFF }

    companion object {
        const val EXTRA_TARGET_MODE = "com.freedpi.proxy.extra.TARGET_MODE"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(initialMode: BypassMode?, onTargetConsumed: () -> Unit) {
    val context = LocalContext.current
    val viewModel: MainViewModel = viewModel()

    val state by viewModel.state.collectAsState()
    val diagnostics by viewModel.diagnostics.collectAsState()
    val sources by viewModel.sources.collectAsState()
    val probes by viewModel.probes.collectAsState()
    val testing by viewModel.testing.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val messages by viewModel.messages.collectAsState()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var pendingMode by remember { mutableStateOf<BypassMode?>(null) }

    val vpnPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val mode = pendingMode
        pendingMode = null
        if (mode != null && result.resultCode == Activity.RESULT_OK) {
            BypassController.start(context, mode)
        }
    }

    val notifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(initialMode) {
        val mode = initialMode ?: return@LaunchedEffect
        onTargetConsumed()
        val permission = BypassController.permissionIntent(context)
        if (permission == null) {
            BypassController.start(context, mode)
        } else {
            pendingMode = mode
            vpnPermission.launch(permission)
        }
    }

    fun selectMode(mode: BypassMode) {
        if (mode == BypassMode.OFF) {
            BypassController.stop(context)
            return
        }
        val permission = BypassController.permissionIntent(context)
        if (permission == null) {
            BypassController.start(context, mode)
        } else {
            pendingMode = mode
            vpnPermission.launch(permission)
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("FreeDpi") }) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Статус") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Подписки") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Настройки") })
            }
            when (tab) {
                0 -> HomeScreen(
                    state = state,
                    diagnostics = diagnostics,
                    onMode = { selectMode(it) },
                    onReconnect = { BypassController.reconnect(context) },
                    onStop = { BypassController.stop(context) },
                )

                1 -> SubscriptionsScreen(
                    sources = sources,
                    probes = probes,
                    testing = testing,
                    busy = busy,
                    messages = messages,
                    onAddSource = { name, url -> viewModel.addSource(name, url) },
                    onRemove = { id -> viewModel.removeSource(id) },
                    onRace = { source, enabled -> viewModel.setRace(source, enabled) },
                    onMirrors = { source, mirrors -> viewModel.saveMirrors(source, mirrors) },
                    onRefresh = { source -> viewModel.refresh(source) },
                    onTest = { url -> viewModel.testMirror(url) },
                )

                else -> SettingsScreen(
                    state = state,
                    onPreset = { preset -> viewModel.setPreset(preset) },
                    onDoh = { url -> viewModel.setDoh(url) },
                )
            }
        }
    }
}
