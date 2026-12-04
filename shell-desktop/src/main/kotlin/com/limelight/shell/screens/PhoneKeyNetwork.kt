package com.limelight.shell.screens

import com.limelight.shell.platform.Context
import java.net.Inet4Address
import java.net.NetworkInterface

/** Nothing to hold on DELOS for Linux: a computer's network adapter has no power saving the app can lock off. */
internal fun holdWifi(@Suppress("UNUSED_PARAMETER") context: Context): () -> Unit = {}

/** The bytes of the app asset at [path], bundled on the desktop as the resource /assets/[path]. */
internal fun readAsset(@Suppress("UNUSED_PARAMETER") context: Context, path: String): ByteArray =
    Context::class.java.getResourceAsStream("/assets/$path")?.use { it.readBytes() } ?: throw java.io.FileNotFoundException(path)

/**
 * The computer's site-local IPv4 address on a physical adapter that is up (Wi-Fi or Ethernet; loopback, virtual and point-to-point
 * links such as a VPN are skipped), where the phone on the same network can reach it; null without one.
 */
internal fun localAddress(@Suppress("UNUSED_PARAMETER") context: Context): Inet4Address? =
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual && !it.isPointToPoint }
        .firstNotNullOfOrNull { adapter -> adapter.inetAddresses.toList().filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress } }
