package com.jobhunter2.pages

import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import javax.net.SocketFactory

/** Networks that are not the public internet, from the IANA registries of special addresses. */
private val SPECIAL_IPV4 =
    listOf(
        "0.0.0.0/8",
        "10.0.0.0/8",
        "100.64.0.0/10",
        "127.0.0.0/8",
        "169.254.0.0/16",
        "172.16.0.0/12",
        "192.0.0.0/24",
        "192.0.2.0/24",
        "192.88.99.0/24",
        "192.168.0.0/16",
        "198.18.0.0/15",
        "198.51.100.0/24",
        "203.0.113.0/24",
        // Multicast, reserved and broadcast.
        "224.0.0.0/3",
    ).map(::Network)

/** Everything outside of it is local, special or has an IPv4 address inside, so it can lead back to us. */
private val GLOBAL_IPV6 = Network("2000::/3")

/** Special parts of [GLOBAL_IPV6]: tunnels, documentation, 6to4. */
private val SPECIAL_IPV6 = listOf("2001::/23", "2001:db8::/32", "2002::/16", "3fff::/20").map(::Network)

/** Only public addresses may be opened (spec 002, FR-6). Java itself turns `::ffff:10.0.0.1` into `10.0.0.1`. */
internal fun InetAddress.isPublic(): Boolean =
    when (this) {
        is Inet4Address -> SPECIAL_IPV4.none { this in it }
        is Inet6Address -> this in GLOBAL_IPV6 && SPECIAL_IPV6.none { this in it }
        else -> false
    }

private class Network(
    cidr: String,
) {
    private val prefix = InetAddress.getByName(cidr.substringBefore('/')).address
    private val bits = cidr.substringAfter('/').toInt()

    operator fun contains(address: InetAddress): Boolean {
        val bytes = address.address
        return bytes.size == prefix.size && (0 until bits).all { bytes.bit(it) == prefix.bit(it) }
    }

    private fun ByteArray.bit(index: Int): Int = (this[index / 8].toInt() shr (7 - index % 8)) and 1
}

internal class ForbiddenAddressException : IOException()

/**
 * Checks the address at the moment of the connection. A name can point to a public address when it is checked
 * and to an internal one when it is used, so an earlier check proves nothing (ADR-013).
 */
internal class GuardedSocketFactory(
    private val isAllowed: (InetAddress) -> Boolean,
) : SocketFactory() {
    override fun createSocket(): Socket =
        object : Socket() {
            override fun connect(endpoint: SocketAddress?, timeout: Int) {
                val address = (endpoint as? InetSocketAddress)?.address
                if (address == null || !isAllowed(address)) throw ForbiddenAddressException()
                super.connect(endpoint, timeout)
            }
        }

    // OkHttp uses only the method above. These would connect at once, without the check.
    override fun createSocket(host: String?, port: Int): Socket = throw UnsupportedOperationException()

    override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        throw UnsupportedOperationException()

    override fun createSocket(host: InetAddress?, port: Int): Socket = throw UnsupportedOperationException()

    override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
        throw UnsupportedOperationException()
}
