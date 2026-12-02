// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test
import org.junit.Assert.*

class LibraryArtworkTest {
    @Test fun missingCredentialsAndInvalidServicesUseFallbackWithoutNetwork() {
        val root = Files.createTempDirectory("delos-provider-test")
        try {
            val provider = LibraryArtwork("", "", root)
            assertFalse(provider.configured()); assertTrue(provider.load("Fixture").images.isEmpty())
            assertFalse(LibraryArtwork.validService("http://example.com"))
            assertFalse(LibraryArtwork.validImage("https://example.com/cover.png"))
            assertFalse(LibraryArtwork.validImage("https://steamgriddb.com.evil.test/image.png"))
            assertTrue(LibraryArtwork.validImage("https://cdn2.steamgriddb.com/hero.png"))
        } finally { root.toFile().deleteRecursively() }
    }
    @Test fun exactMatchCacheSurvivesFreshProviderAndDoesNotForwardApiKeyToMetadata() {
        val calls = AtomicInteger(); val root = Files.createTempDirectory("delos-provider-test")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            calls.incrementAndGet()
            val sgdb = exchange.requestURI.path.startsWith("/search/")
            assertEquals(if (sgdb) "Bearer test-key" else null, exchange.requestHeaders.getFirst("Authorization"))
            val body = if (sgdb) "{\"data\":[]}" else "[{\"name\":\"Fixture\",\"first_release_date\":946684800,\"summary\":\"Offline fixture metadata\"}]"
            val bytes = body.toByteArray(); exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val first = LibraryArtwork("test-key", base, root, base).load("Fixture")
            assertTrue(first.detail!!.contains("2000")); assertTrue(first.detail.contains("Offline fixture"))
            assertEquals(2, calls.get())
            val restarted = LibraryArtwork("", "", root).load("Fixture")
            assertEquals(first.detail, restarted.detail); assertEquals(2, calls.get())
            assertNull(LibraryArtwork("", base, root).load("Different game").detail)
        } finally { server.stop(0); root.toFile().deleteRecursively() }
    }
    @Test fun steamGridRequestsAllStaticRolesAndRejectsUntrustedImageLocations() {
        val root = Files.createTempDirectory("delos-provider-roles")
        val queries = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            assertEquals("Bearer fixture-key", exchange.requestHeaders.getFirst("Authorization"))
            val search = exchange.requestURI.path.startsWith("/search/")
            if (!search) queries += exchange.requestURI.toString()
            val text = if (search) """{"data":[{"id":7,"name":"Fixture"}]}""" else
                """{"data":[{"url":"http://127.0.0.1/untrusted-image.png"}]}"""
            val bytes = text.toByteArray(); exchange.sendResponseHeaders(200, bytes.size.toLong());exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            assertTrue(LibraryArtwork("fixture-key", "", root, base).load("Fixture").images.isEmpty())
            assertEquals(4, queries.size)
            assertTrue(queries.all { it.contains("types=static") && it.contains("nsfw=false") && it.contains("humor=false") })
            assertTrue(queries.any { it.startsWith("/heroes/game/7") }); assertTrue(queries.any { it.startsWith("/logos/game/7") })
        } finally { server.stop(0); root.toFile().deleteRecursively() }
    }
    @Test fun textureRolesBoundDecodedMemoryAndMalformedImagesKeepFallbackAvailable() {
        val cover = decodeLibraryImage(artworkFixture("cover"), "cover")
        assertEquals(300, cover.width);assertEquals(450, cover.height)
        val hero = decodeLibraryImage(artworkFixture("hero"), "hero")
        assertTrue(hero.width <= 1920 && hero.height <= 1080)
        assertTrue(LibraryArtData(mapOf("cover" to byteArrayOf(1,2,3))).decode().images.isEmpty())
    }
    @Test fun enablingMetadataAfterArtworkLookupDoesNotWaitForUnrelatedCacheTtl() {
        val root = Files.createTempDirectory("delos-provider-enabled")
        val calls = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            calls.incrementAndGet()
            val body = if (exchange.requestURI.path.startsWith("/search/")) """{"data":[]}""" else """[{"name":"Fixture","summary":"Enabled later"}]"""
            val bytes=body.toByteArray();exchange.sendResponseHeaders(200,bytes.size.toLong());exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val base="http://127.0.0.1:${server.address.port}"
            LibraryArtwork("fixture-key", "", root, base).load("Fixture")
            assertEquals("Enabled later", LibraryArtwork("",base,root).load("Fixture").detail)
            assertEquals(2,calls.get())
        } finally { server.stop(0);root.toFile().deleteRecursively() }
    }
    @Test fun sessionCancellationStopsTheEntireProviderJobBeforeFallbackRequests() {
        val root=Files.createTempDirectory("delos-provider-cancel")
        val started=java.util.concurrent.CountDownLatch(1);val release=java.util.concurrent.CountDownLatch(1)
        val calls=AtomicInteger();val failure=java.util.concurrent.atomic.AtomicReference<Throwable>()
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        server.createContext("/") { exchange ->
            calls.incrementAndGet();started.countDown();release.await(3,java.util.concurrent.TimeUnit.SECONDS)
            runCatching { val bytes="{\"data\":[]}".toByteArray();exchange.sendResponseHeaders(200,bytes.size.toLong());exchange.responseBody.use { it.write(bytes) } }
        }
        server.start()
        val base="http://127.0.0.1:${server.address.port}"
        val provider=LibraryArtwork("fixture-key",base,root,base)
        val worker=Thread { try { provider.load("Fixture") } catch (t:Throwable) { failure.set(t) } }
        try {
            worker.start();assertTrue(started.await(3,java.util.concurrent.TimeUnit.SECONDS))
            provider.cancel();release.countDown();worker.join(3000)
            assertFalse(worker.isAlive);assertTrue(failure.get() is java.util.concurrent.CancellationException)
            assertEquals("No IGDB or image fallback request after pause",1,calls.get())
        } finally { provider.cancel();release.countDown();worker.join(3000);server.stop(0);root.toFile().deleteRecursively() }
    }
    @Test fun visibleWindowRemainsBoundedForLargeLibrariesAndKeepsSelectedIdentity() {
        val ids = (1..10000).toList()
        assertEquals(17, artworkWindow(ids, 5000).size)
        assertTrue(5000 in artworkWindow(ids, 5000))
        assertEquals((1..9).toSet(), artworkWindow(ids, null))
        assertEquals((9992..10000).toSet(), artworkWindow(ids, 10000))
        assertTrue(artworkWindow(emptyList(), null).isEmpty())
    }
}
