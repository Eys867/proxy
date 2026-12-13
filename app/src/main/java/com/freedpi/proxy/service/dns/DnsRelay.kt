package com.freedpi.proxy.service.dns

import com.freedpi.proxy.service.tunnel.TunSession
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Reads UDP port 53 packets from the TUN, answers them over DoH and writes the
 * answer back. Runs until the session closes or the job is cancelled.
 *
 * DNS over TCP and IPv6 DNS are not captured in this step.
 */
class DnsRelay(
    private val session: TunSession,
    private val resolver: DohResolver,
    private val onLatency: (Int) -> Unit = {},
    private val minPublishIntervalMs: Long = 700L,
) {

    fun start(scope: CoroutineScope): Job = scope.launch(Dispatchers.IO) {
        val buffer = ByteArray(BUFFER_SIZE)
        var lastPublished = 0L

        while (currentCoroutineContext().isActive) {
            val read = try {
                session.input.read(buffer)
            } catch (e: IOException) {
                break
            }
            if (read <= 0) break

            val query = DnsPackets.parseIpv4Udp(buffer, read) ?: continue
            if (query.destinationPort != DnsPackets.DNS_PORT) continue

            val started = System.nanoTime()
            val answer = resolver.resolve(query.payload) ?: continue
            val reply = DnsPackets.buildUdpReply(query, answer) ?: continue

            try {
                session.output.write(reply)
                session.output.flush()
            } catch (e: IOException) {
                break
            }

            val now = System.currentTimeMillis()
            if (now - lastPublished >= minPublishIntervalMs) {
                lastPublished = now
                onLatency(((System.nanoTime() - started) / 1_000_000L).toInt())
            }
        }
    }

    private companion object {
        const val BUFFER_SIZE = 32_767
    }
}
