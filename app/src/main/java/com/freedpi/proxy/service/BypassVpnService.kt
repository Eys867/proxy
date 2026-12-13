package com.freedpi.proxy.service

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.util.Log
import androidx.core.app.ServiceCompat
import com.freedpi.proxy.R
import com.freedpi.proxy.data.db.AppDatabase
import com.freedpi.proxy.data.subscriptions.SubscriptionManager
import com.freedpi.proxy.service.byedpi.ByeDpiAdapters
import com.freedpi.proxy.service.dns.DohResolver
import com.freedpi.proxy.service.dns.DohServers
import com.freedpi.proxy.service.runners.AntiDpiRunner
import com.freedpi.proxy.service.runners.FreeVpnRunner
import com.freedpi.proxy.service.runners.RunnerUpdate
import com.freedpi.proxy.service.runners.SmartDnsRunner
import com.freedpi.proxy.service.runners.TunnelRunner
import com.freedpi.proxy.service.tunnel.TunControl
import com.freedpi.proxy.service.tunnel.TunSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The one and only VPN service of the app.
 *
 * It owns the TUN descriptors, the mode runner, the foreground notification and
 * the shared state. Modes are mutually exclusive: every switch tears the old one
 * down before the new one starts, and a generation counter makes stale requests
 * harmless when they finish late.
 */
class BypassVpnService : VpnService(), TunControl {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val transition = Mutex()

    private lateinit var notifications: BypassNotifications
    private lateinit var picker: NodePicker

    private val sessions = mutableSetOf<TunSession>()

    private var runner: TunnelRunner? = null
    private var stateWatcher: Job? = null

    /** Grows on every start/stop request; older requests stop at the next checkpoint. */
    @Volatile
    private var generation = 0

    @Volatile
    private var foreground = false

    override fun onCreate() {
        super.onCreate()
        BypassStateStore.initialize(this)
        notifications = BypassNotifications(this)
        notifications.ensureChannel()

        val database = AppDatabase.get(this)
        val manager = SubscriptionManager(
            sourceDao = database.subscriptionSourceDao(),
            mirrorDao = database.mirrorMetricDao(),
            nodeDao = database.proxyNodeDao(),
        )
        picker = NodePicker(manager, database.proxyNodeDao())

        stateWatcher = scope.launch {
            BypassStateStore.state.collect { current ->
                if (foreground) goForeground(current)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        BypassStateStore.initialize(this)
        // Every entry point must reach startForeground quickly, so do it first.
        goForeground(BypassStateStore.state.value)

        when (intent?.action) {
            BypassActions.ACTION_STOP -> requestStop(clearMode = true)
            BypassActions.ACTION_RECONNECT -> requestStart(rememberedMode(), reconnect = true)
            BypassActions.ACTION_TOGGLE -> {
                if (BypassStateStore.state.value.isActive) {
                    requestStop(clearMode = false)
                } else {
                    requestStart(rememberedMode())
                }
            }

            BypassActions.ACTION_SET_MODE -> {
                val mode = BypassMode.fromWire(intent.getStringExtra(BypassActions.EXTRA_MODE))
                BypassStateStore.setMode(this, mode)
                if (mode == BypassMode.OFF) requestStop(clearMode = false) else requestStart(mode)
            }

            BypassActions.ACTION_START, null -> {
                val mode = intent?.getStringExtra(BypassActions.EXTRA_MODE)
                    ?.let(BypassMode::fromWire)
                    ?: rememberedMode()
                if (mode == BypassMode.OFF) requestStop(clearMode = false) else requestStart(mode)
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        Log.i(TAG, "onRevoke: the system withdrew the VPN permission")
        nextGeneration()
        scope.launch {
            withContext(NonCancellable) { transition.withLock { stopRunnerLocked() } }
            BypassStateStore.update(this@BypassVpnService) {
                it.copy(phase = BypassPhase.IDLE, error = null, badge = null, detail = null, latencyMs = null)
            }
            stopForegroundAndSelf()
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        nextGeneration()
        stateWatcher?.cancel()
        runCatching {
            runBlocking {
                withTimeoutOrNull(CLEANUP_TIMEOUT_MS) {
                    transition.withLock { stopRunnerLocked() }
                }
            }
        }
        closeAllSessions()
        foreground = false
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ modes ---

    private fun rememberedMode(): BypassMode =
        BypassStateStore.state.value.mode.takeIf { it != BypassMode.OFF } ?: BypassMode.FREE_VPN

    private fun nextGeneration(): Int {
        generation += 1
        return generation
    }

    private fun requestStart(mode: BypassMode, reconnect: Boolean = false) {
        val token = nextGeneration()
        scope.launch {
            transition.withLock {
                if (token != generation) return@withLock
                stopRunnerLocked()

                val permission = VpnService.prepare(this@BypassVpnService)
                if (permission != null) {
                    failLocked(getString(R.string.error_no_permission))
                    return@withLock
                }

                BypassStateStore.update(this@BypassVpnService) {
                    it.copy(
                        mode = mode,
                        phase = BypassPhase.STARTING,
                        error = null,
                        badge = null,
                        detail = null,
                        latencyMs = null,
                        since = 0L,
                        reconnectToken = if (reconnect) it.reconnectToken + 1 else it.reconnectToken,
                    )
                }
                goForeground(BypassStateStore.state.value)

                val newRunner = buildRunner(mode, token)
                runner = newRunner
                val started = runCatching { newRunner.start() }
                    .getOrElse { Result.failure(it) }

                if (token != generation) {
                    runCatching { newRunner.stop() }
                    if (runner === newRunner) runner = null
                    return@withLock
                }

                if (started.isSuccess) {
                    BypassStateStore.update(this@BypassVpnService) {
                        it.copy(phase = BypassPhase.CONNECTED, error = null, since = System.currentTimeMillis())
                    }
                } else {
                    failLocked(started.exceptionOrNull()?.message ?: getString(R.string.error_start_failed))
                }
            }
        }
    }

    private fun requestStop(clearMode: Boolean) {
        nextGeneration()
        scope.launch {
            withContext(NonCancellable) { transition.withLock { stopRunnerLocked() } }
            BypassStateStore.update(this@BypassVpnService) {
                it.copy(
                    mode = if (clearMode) BypassMode.OFF else it.mode,
                    phase = BypassPhase.IDLE,
                    error = null,
                    badge = null,
                    detail = null,
                    latencyMs = null,
                    since = 0L,
                )
            }
            stopForegroundAndSelf()
        }
    }

    /** Error path that runs while the transition lock is held. */
    private suspend fun failLocked(message: String) {
        stopRunnerLocked()
        BypassStateStore.update(this@BypassVpnService) {
            it.copy(phase = BypassPhase.ERROR, error = message, detail = null, latencyMs = null)
        }
        stopForegroundAndSelf()
    }

    private fun buildRunner(mode: BypassMode, token: Int): TunnelRunner {
        val state = BypassStateStore.state.value
        val publish: (RunnerUpdate) -> Unit = { update ->
            if (token == generation) onRunnerUpdate(update)
        }
        return when (mode) {
            BypassMode.FREE_VPN -> FreeVpnRunner(
                tun = this,
                picker = picker,
                scope = scope,
                publish = publish,
            )

            BypassMode.SMART_DNS -> SmartDnsRunner(
                tun = this,
                resolver = DohResolver(
                    endpoint = state.dohUrl,
                    extraEndpoints = DohServers.presets,
                ),
                scope = scope,
                publish = publish,
            )

            BypassMode.ANTI_DPI -> AntiDpiRunner(
                tun = this,
                adapter = ByeDpiAdapters.create(),
                resolver = DohResolver(
                    endpoint = state.dohUrl,
                    extraEndpoints = DohServers.presets,
                ),
                preset = state.preset,
                dohUrl = state.dohUrl,
                scope = scope,
                publish = publish,
            )

            BypassMode.OFF -> error("OFF has no runner")
        }
    }

    private fun onRunnerUpdate(update: RunnerUpdate) {
        val error = update.error
        if (error != null) {
            val token = generation
            scope.launch {
                transition.withLock {
                    if (token == generation) failLocked(error)
                }
            }
            return
        }
        BypassStateStore.update(this) { current ->
            current.copy(
                latencyMs = update.latencyMs ?: current.latencyMs,
                badge = update.badge ?: current.badge,
                detail = update.detail ?: current.detail,
                error = null,
            )
        }
    }

    // ------------------------------------------------------------------- teardown ---

    private suspend fun stopRunnerLocked() {
        val current = runner
        runner = null
        if (current != null) {
            runCatching { withTimeoutOrNull(STOP_TIMEOUT_MS) { current.stop() } }
        }
        closeAllSessions()
    }

    private fun closeAllSessions() {
        val copy = synchronized(sessions) {
            val snapshot = sessions.toList()
            sessions.clear()
            snapshot
        }
        copy.forEach { it.close() }
    }

    // ------------------------------------------------------------------ TunControl ---

    override fun establish(configure: VpnService.Builder.() -> Unit): TunSession? {
        val builder = Builder()
            .setSession(getString(R.string.vpn_session_name))
            .setMtu(TUN_MTU)
            .setBlocking(true)

        // Our own DNS/DoH sockets must bypass the tunnel, or they would loop.
        runCatching { builder.addDisallowedApplication(packageName) }
            .onFailure { Log.w(TAG, "cannot exclude own traffic: ${it.message}") }

        builder.configure()
        val descriptor = runCatching { builder.establish() }.getOrNull() ?: return null
        val session = TunSession(descriptor)
        synchronized(sessions) { sessions += session }
        return session
    }

    // ------------------------------------------------------------------ foreground ---

    @SuppressLint("InlinedApi")
    private fun goForeground(state: BypassState) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notifications.build(state), type)
        }.onSuccess {
            foreground = true
        }.onFailure {
            Log.e(TAG, "startForeground failed: ${it.message}")
        }
    }

    private fun stopForegroundAndSelf() {
        foreground = false
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
    }

    companion object {
        private const val TAG = "BypassVpnService"

        const val NOTIFICATION_ID = 4711

        private const val TUN_MTU = 1500
        private const val STOP_TIMEOUT_MS = 3_000L
        private const val CLEANUP_TIMEOUT_MS = 2_000L
    }
}
