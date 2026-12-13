package com.freedpi.proxy.service.runners

import com.freedpi.proxy.service.BypassBadge
import com.freedpi.proxy.service.BypassMode

/** One progress report from a runner to the service. */
data class RunnerUpdate(
    val latencyMs: Int? = null,
    val badge: BypassBadge? = null,
    val detail: String? = null,
    /** Non-null means the tunnel is gone and the service must report an error. */
    val error: String? = null,
)

/**
 * One tunnel mode. [start] finishes when the mode is connected; failover and
 * background work continue in the runner's own jobs and end on [stop].
 */
interface TunnelRunner {
    val mode: BypassMode
    suspend fun start(): Result<Unit>
    suspend fun stop()
}
