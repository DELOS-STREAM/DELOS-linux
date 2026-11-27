// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.discovery

import java.net.Inet6Address
import java.net.InetAddress

/** Parses `host`, `host:port`, `[IPv6]`, or `[IPv6]:port` for the existing GameStream host flow. */
fun parseManualGameStreamHost(input: String): LinuxDiscoveredHost {
    val value = input.trim()
    require(value.isNotEmpty()) { "Enter a host name or IP address" }

    val host: String
    val port: Int
    if (value.startsWith('[')) {
        val end = value.indexOf(']')
        require(end > 1) { "IPv6 address must be enclosed in brackets" }
        host = value.substring(1, end)
        val suffix = value.substring(end + 1)
        require(suffix.isEmpty() || suffix.startsWith(':')) { "Expected an optional :port after the address" }
        port = if (suffix.isEmpty()) DEFAULT_GAMESTREAM_PORT else parsePort(suffix.drop(1))
        require(host.count { it == ':' } >= 2 && host.matches(Regex("[0-9A-Fa-f:.]+")) &&
            runCatching { InetAddress.getByName(host) is Inet6Address }.getOrDefault(false)) {
            "Enter a valid bracketed IPv6 address"
        }
    } else {
        val colonCount = value.count { it == ':' }
        require(colonCount <= 1) { "Enclose IPv6 addresses in brackets" }
        val separator = value.lastIndexOf(':')
        host = if (separator < 0) value else value.substring(0, separator)
        port = if (separator < 0) DEFAULT_GAMESTREAM_PORT else parsePort(value.substring(separator + 1))
        require(host.length <= 253 && host.matches(Regex("[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?"))) {
            "Enter a valid DNS name or IPv4 address"
        }
        require(host.split('.').all { it.isNotEmpty() && it.length <= 63 }) { "Host name contains an invalid label" }
    }
    return LinuxDiscoveredHost(host, port, listOf(host))
}

private fun parsePort(text: String): Int {
    require(text.isNotEmpty() && text.all(Char::isDigit)) { "Port must be a number from 1 to 65535" }
    return text.toIntOrNull()?.takeIf { it in 1..65535 }
        ?: throw IllegalArgumentException("Port must be a number from 1 to 65535")
}

private const val DEFAULT_GAMESTREAM_PORT = 47989
