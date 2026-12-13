package com.freedpi.proxy.service.dns

/**
 * Minimal IPv4/UDP codec for the TUN device.
 *
 * Only plain IPv4 UDP datagrams are handled. Fragments are dropped and IPv6 is
 * not captured, because the tunnel only routes IPv4 DNS traffic.
 */
object DnsPackets {

    private const val IPV4_HEADER = 20
    private const val UDP_HEADER = 8
    private const val PROTOCOL_UDP = 17
    private const val TTL = 64
    private const val MAX_PACKET = 1500

    const val DNS_PORT = 53

    data class UdpQuery(
        val sourceAddress: ByteArray,
        val destinationAddress: ByteArray,
        val sourcePort: Int,
        val destinationPort: Int,
        val payload: ByteArray,
    )

    /** Parses one packet read from the TUN. Returns null for anything but IPv4 UDP. */
    fun parseIpv4Udp(packet: ByteArray, length: Int): UdpQuery? {
        if (length < IPV4_HEADER + UDP_HEADER) return null
        if (((packet[0].toInt() shr 4) and 0x0F) != 4) return null
        val headerLength = (packet[0].toInt() and 0x0F) * 4
        if (headerLength < IPV4_HEADER || headerLength + UDP_HEADER > length) return null
        if ((packet[9].toInt() and 0xFF) != PROTOCOL_UDP) return null

        val totalLength = readUShort(packet, 2)
        if (totalLength < headerLength + UDP_HEADER || totalLength > length) return null

        val fragmentField = readUShort(packet, 6)
        if ((fragmentField and 0x2000) != 0 || (fragmentField and 0x1FFF) != 0) return null

        val sourcePort = readUShort(packet, headerLength)
        val destinationPort = readUShort(packet, headerLength + 2)
        val udpLength = readUShort(packet, headerLength + 4)
        if (udpLength <= UDP_HEADER) return null

        val payloadLength = udpLength - UDP_HEADER
        val payloadStart = headerLength + UDP_HEADER
        if (payloadStart + payloadLength > totalLength) return null

        return UdpQuery(
            sourceAddress = packet.copyOfRange(12, 16),
            destinationAddress = packet.copyOfRange(16, 20),
            sourcePort = sourcePort,
            destinationPort = destinationPort,
            payload = packet.copyOfRange(payloadStart, payloadStart + payloadLength),
        )
    }

    /** Builds the answer packet for [query]. Null when the answer does not fit the MTU. */
    fun buildUdpReply(query: UdpQuery, payload: ByteArray): ByteArray? {
        val udpLength = UDP_HEADER + payload.size
        val totalLength = IPV4_HEADER + udpLength
        if (totalLength > MAX_PACKET) return null

        val packet = ByteArray(totalLength)
        packet[0] = 0x45
        writeUShort(packet, 2, totalLength)
        writeUShort(packet, 4, 0)
        writeUShort(packet, 6, 0)
        packet[8] = TTL.toByte()
        packet[9] = PROTOCOL_UDP.toByte()
        // Source and destination swap places.
        System.arraycopy(query.destinationAddress, 0, packet, 12, 4)
        System.arraycopy(query.sourceAddress, 0, packet, 16, 4)

        writeUShort(packet, IPV4_HEADER, query.destinationPort)
        writeUShort(packet, IPV4_HEADER + 2, query.sourcePort)
        writeUShort(packet, IPV4_HEADER + 4, udpLength)
        // UDP checksum stays zero: optional for IPv4 and accepted by every stack.
        writeUShort(packet, IPV4_HEADER + 6, 0)
        System.arraycopy(payload, 0, packet, IPV4_HEADER + UDP_HEADER, payload.size)

        writeUShort(packet, 10, 0)
        writeUShort(packet, 10, checksum(packet, 0, IPV4_HEADER))
        return packet
    }

    private fun readUShort(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    private fun writeUShort(data: ByteArray, offset: Int, value: Int) {
        data[offset] = ((value shr 8) and 0xFF).toByte()
        data[offset + 1] = (value and 0xFF).toByte()
    }

    private fun checksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0
        var index = offset
        var remaining = length
        while (remaining > 1) {
            sum += readUShort(data, index)
            index += 2
            remaining -= 2
        }
        if (remaining == 1) sum += (data[index].toInt() and 0xFF) shl 8
        while ((sum shr 16) != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum.inv() and 0xFFFF
    }
}
