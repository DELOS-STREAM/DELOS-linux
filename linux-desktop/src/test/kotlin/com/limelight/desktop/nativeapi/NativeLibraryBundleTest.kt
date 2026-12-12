// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Moonlight core an extracted adapter loads (DELOS-STREAM/DELOS-linux#18): a core an older DELOS left in the cache is replaced by
 * the bundled one, never trusted; an adapter from a build tree still takes the core beside it.
 */
class NativeLibraryBundleTest {
    private val home = Files.createTempDirectory("delos-native-bundle")
    private val bundledCore = byteArrayOf(1, 2, 3, 4)
    private val bundled: (String) -> ByteArray? = { name -> bundledCore.takeIf { name == "libmoonlight-common-c.so" } }

    @AfterTest fun clean() {
        home.toFile().deleteRecursively()
    }

    @Test fun anOlderCoreInTheCacheIsReplacedByTheBundledOne() {
        val cache = Files.createDirectories(home.resolve("cache/delos/native/linux-x86_64"))
        Files.write(cache.resolve("libmoonlight-common-c.so"), byteArrayOf(9, 9))
        val adapter = cache.resolve("libdelos-core-bridge.so")

        val core = NativeLibraryBundle.moonlightDependency(adapter, home.resolve("cache"), bundled)

        assertEquals(cache.resolve("libmoonlight-common-c.so"), core)
        assertContentEquals(bundledCore, Files.readAllBytes(cache.resolve("libmoonlight-common-c.so")))
    }

    @Test fun aBuildTreeAdapterTakesTheCoreBesideIt() {
        val tree = Files.createDirectories(home.resolve("build/native"))
        val beside = Files.write(tree.resolve("libmoonlight-common-c.so"), byteArrayOf(7))

        val core = NativeLibraryBundle.moonlightDependency(tree.resolve("libdelos-core-bridge.so"), home.resolve("cache"), bundled)

        assertEquals(beside, core)
        assertContentEquals(byteArrayOf(7), Files.readAllBytes(beside))
    }

    @Test fun withoutABundledCoreACachedAdapterLoadsNoStaleCore() {
        val cache = Files.createDirectories(home.resolve("cache/delos/native/linux-x86_64"))
        Files.write(cache.resolve("libmoonlight-common-c.so"), byteArrayOf(9, 9))

        assertNull(NativeLibraryBundle.moonlightDependency(cache.resolve("libdelos-core-bridge.so"), home.resolve("cache")) { null })
    }

    /** A portable release's OpenSSL and FFmpeg (bundled-libraries.txt) land beside the adapter, where its RUNPATH $ORIGIN looks. */
    @Test fun theBundledLibrariesAreUnpackedBesideTheAdapter() {
        val files = mapOf(
            "libdelos-core-bridge.so" to byteArrayOf(1),
            "bundled-libraries.txt" to "libcrypto.so.4\nlibavcodec.so.62\n".toByteArray(),
            "libcrypto.so.4" to byteArrayOf(2, 2),
            "libavcodec.so.62" to byteArrayOf(3, 3, 3),
        )
        val cache = Files.createDirectories(home.resolve("cache/delos/native/linux-x86_64"))
        Files.write(cache.resolve("libcrypto.so.4"), byteArrayOf(9))

        val bridge = NativeLibraryBundle.extract("libdelos-core-bridge.so", home.resolve("cache")) { files[it] }

        assertEquals(cache.resolve("libdelos-core-bridge.so"), bridge)
        assertContentEquals(byteArrayOf(2, 2), Files.readAllBytes(cache.resolve("libcrypto.so.4")))
        assertContentEquals(byteArrayOf(3, 3, 3), Files.readAllBytes(cache.resolve("libavcodec.so.62")))
    }

    @Test fun aBundledNameThatLeavesTheCacheIsRefused() {
        val files = mapOf(
            "libdelos-core-bridge.so" to byteArrayOf(1),
            "bundled-libraries.txt" to "../libcrypto.so.4\n".toByteArray(),
            "../libcrypto.so.4" to byteArrayOf(2),
        )

        assertFailsWith<IllegalArgumentException> {
            NativeLibraryBundle.extract("libdelos-core-bridge.so", home.resolve("cache")) { files[it] }
        }
        assertTrue(Files.notExists(home.resolve("cache/delos/native/libcrypto.so.4")))
    }
}
