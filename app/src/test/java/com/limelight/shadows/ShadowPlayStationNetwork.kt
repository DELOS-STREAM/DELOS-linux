package com.limelight.shadows

import com.limelight.ps.PsDiscovery
import com.limelight.ps.PsHost
import com.limelight.ps.PsException
import com.limelight.ps.remote.PsStun
import com.limelight.ps.remote.PsnNotifications
import com.limelight.ps.remote.PsnPush
import okhttp3.OkHttpClient
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/** The search for consoles without a network: [answers] is who answers, [woken] who was woken. */
@Implements(PsDiscovery::class, isInAndroidSdk = false)
class ShadowPsDiscovery {
    @Implementation fun search(target: InetAddress, timeoutMs: Int, stopWhen: (PsHost) -> Boolean): List<PsHost> = answers
    @Implementation fun wake(host: InetAddress, ps5: Boolean, registKey: ByteArray) { woken += host }

    companion object {
        @Volatile var answers = emptyList<PsHost>()
        val woken = java.util.concurrent.CopyOnWriteArrayList<InetAddress>()
    }
}

/** The measurement of the path to a console: nobody answers it here, which takes its time-outs; the session goes on with the usual values. */
@Implements(className = "com.limelight.ps.PsSenkusha", isInAndroidSdk = false)
class ShadowPsSenkusha {
    @Implementation(methodName = "run") fun run(): Any = Class.forName("com.limelight.ps.PsNetwork").getDeclaredConstructor(Int::class.java, Int::class.java, Int::class.java, Boolean::class.java)
        .newInstance(1454, 1454, 1, false)
}

/** PSN's push socket without a network: [notifications] is what its messages go to, [failures] how many tries end without a connection. */
@Implements(PsnPush::class, isInAndroidSdk = false)
class ShadowPsnPush {
    @Implementation fun __constructor__(notifications: PsnNotifications) { Companion.notifications = notifications }
    @Implementation fun connect(fqdn: String, token: String, client: OkHttpClient, url: String) {
        tries++
        if (failures > 0) { failures--; throw PsException("PSN push: no answer") }
    }
    @Implementation fun close() { closed = true }

    companion object {
        @Volatile var notifications: PsnNotifications? = null
        @Volatile var failures = 0
        @Volatile var tries = 0
        @Volatile var closed = false
        fun reset() { notifications = null; failures = 0; tries = 0; closed = false }
    }
}

/** How this network looks from outside without asking anybody: every port stays itself on [address], or nothing answers (null). */
@Implements(PsStun::class, isInAndroidSdk = false)
class ShadowPsStun {
    @Implementation fun resolve(servers: List<Pair<String, Int>>): List<InetSocketAddress> = emptyList()
    @Implementation fun discover(socket: DatagramSocket, servers: List<InetSocketAddress>, allocation: Boolean, timeoutMs: Int): Pair<InetSocketAddress, Int?>? =
        address?.let { InetSocketAddress(it, socket.localPort) to 0 }

    companion object { @Volatile var address: String? = "198.51.100.1" }
}
