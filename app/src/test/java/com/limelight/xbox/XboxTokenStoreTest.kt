package com.limelight.xbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.online.TokenSeal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The kept sign-in: sealed only, forgotten when its key is gone, and never plain text. */
@RunWith(RobolectricTestRunner::class)
class XboxTokenStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private class FakeSeal(var broken: Boolean = false) : TokenSeal {
        private fun turn(bytes: ByteArray): ByteArray { check(!broken); return bytes.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() }
        override fun seal(plain: ByteArray) = turn(plain)
        override fun open(sealed: ByteArray) = turn(sealed)
    }

    @Test fun theRefreshTokenIsKeptSealedAndForgottenWithItsKey() {
        val seal = FakeSeal()
        fun store() = XboxTokenStore(context, XboxLog { }, { seal })
        store().refreshToken = Secrets.REFRESH
        assertEquals(Secrets.REFRESH, store().refreshToken)
        val prefs = context.getSharedPreferences("xbox", Context.MODE_PRIVATE)
        assertFalse(prefs.all.values.any { Secrets.REFRESH in it.toString() })
        seal.broken = true
        assertNull(store().refreshToken)
        seal.broken = false
        assertNull("an unreadable record is gone for good", store().refreshToken)
        // A device that cannot seal keeps nothing
        seal.broken = true
        store().refreshToken = Secrets.REFRESH
        assertFalse(prefs.contains("sealed"))
        assertEquals(store().installId, store().installId)
    }

    @Test fun theProfileIsKeptSealedWithItsPictureInTheCacheAndGoesWhole() {
        val seal = FakeSeal()
        val picture = java.io.File(context.cacheDir, "xbox/player")
        val prefs = context.getSharedPreferences("xbox", Context.MODE_PRIVATE)
        val cache = XboxProfileCache(context, XboxLog { }, { seal })
        cache.write(XboxKeptProfile(Secrets.GAMERTAG, 48250, 7, byteArrayOf(1, 2), Secrets.PICTURE, "v1", Secrets.REAL_NAME))
        fun read() = XboxProfileCache(context, XboxLog { }, { seal }).read()
        assertEquals(listOf(Secrets.GAMERTAG, 48250, 7L, 2, Secrets.PICTURE, "v1", Secrets.REAL_NAME), read()!!.let { listOf(it.gamertag, it.gamerscore, it.at, it.picture?.size, it.address, it.version, it.name) })
        assertFalse(prefs.all.values.any { Secrets.GAMERTAG in it.toString() || Secrets.REAL_NAME in it.toString() || Secrets.PICTURE in it.toString() })
        // The system emptied the cache: the rest stays and is no longer fresh
        picture.delete()
        assertEquals(0L, read()!!.at)
        cache.write(XboxKeptProfile(Secrets.GAMERTAG, null, 7, null))
        assertEquals("one without a picture is whole", 7L, read()!!.at)
        cache.write(XboxKeptProfile(Secrets.GAMERTAG, 1, 7, byteArrayOf(1)))
        cache.write(null)
        assertNull(read())
        assertFalse(picture.exists() || prefs.contains("profile"))
        // A key that is gone takes the picture along
        cache.write(XboxKeptProfile(Secrets.GAMERTAG, 1, 7, byteArrayOf(1)))
        seal.broken = true
        assertNull(read())
        assertFalse(picture.exists() || prefs.contains("profile"))
    }

    /** The picture's download: whole, never more than its limit, and no redirect to somewhere else. */
    @Test fun aPictureComesWholeOrNotAtAll() {
        val answers = mapOf("/ok" to ("200 OK" to 3), "/large" to ("200 OK" to 2 * 1024 * 1024 + 1), "/gone" to ("404 Not Found" to 0), "/moved" to ("302 Found" to 0))
        java.net.ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress()).use { server ->
            val asked = java.util.Collections.synchronizedList(ArrayList<String>())
            kotlin.concurrent.thread(isDaemon = true) {
                while (true) runCatching { server.accept() }.getOrElse { return@thread }.use { socket ->
                    val head = socket.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine()?.takeIf(String::isNotEmpty) }.toList() }
                    val path = head.first().split(' ')[1].also(asked::add)
                    val (status, size) = answers.getValue(path)
                    runCatching { socket.getOutputStream().apply {
                        write("HTTP/1.1 $status\r\nLocation: /ok\r\nETag: \"v1\"\r\nContent-Length: $size\r\nConnection: close\r\n\r\n".toByteArray())
                        write(ByteArray(size))
                        flush()
                    } }
                }
            }
            fun fetch(path: String, version: String? = null) = OkXboxPictures.fetch("http://127.0.0.1:${server.localPort}$path", version)
            assertEquals(3 to "\"v1\"", fetch("/ok")!!.run { bytes.size to version })
            assertNull("the same version again", fetch("/ok", "\"v1\""))
            assertEquals(3, fetch("/ok", "\"v0\"")!!.bytes.size)
            for (path in listOf("/large", "/gone", "/moved")) org.junit.Assert.assertThrows(java.io.IOException::class.java) { fetch(path) }
            assertEquals("the redirect was not followed", 3, asked.count { it == "/ok" })
        }
    }
}
