package com.limelight.update

import com.limelight.shell.platform.JsonSharedPreferences
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class LinuxReleaseCheckTest {
    private fun release(tag: String, draft: Boolean = false, prerelease: Boolean = false,
                        page: String = "https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/$tag", assets: List<String> = emptyList()) =
        """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"html_url":"$page","body":"notes of $tag","assets":[${
            assets.joinToString(",") { """{"name":"$it","size":1000,"browser_download_url":"https://github.com/DELOS-STREAM/DELOS-linux/releases/download/$tag/$it"}""" }
        }]}"""

    private val sha = "a".repeat(64)
    private val v18 = listOf("delos-linux-1.8.0-x86_64.tar.gz", "delos-linux-1.8.0-x86_64.flatpak", "delos-linux-1.8.0-1-x86_64.pkg.tar.zst", "SHA256SUMS")
    private var sums = v18.dropLast(1).joinToString("\n") { "$sha  $it" }
    private var list = "[${release("v1.8.0", assets = v18)},${release("v1.7.0")}]"
    private val requests = mutableListOf<String>()

    private fun check(install: LinuxInstall?, version: String = "1.7.0"): CheckResult {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            requests += url
            val body = when {
                url == LinuxReleaseCheck.RELEASES_URL -> list
                url.endsWith("/SHA256SUMS") -> sums
                else -> null
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (body != null) 200 else 404).message("")
                .body((body ?: "").toResponseBody("application/json".toMediaType())).build()
        }.build()
        val prefs = JsonSharedPreferences(File(Files.createTempDirectory("prefs").toFile(), "p.json"))
        return LinuxReleaseCheck(UpdateHttp(client, "Delos/$version"), UpdateStore(prefs), version, offersUpdates = true, install = install, log = {}).check()
    }

    @Test
    fun `the newest version wins whatever the list order, compared as versions`() {
        val json = "[${release("v1.7.0")},${release("v1.10.0")},${release("v1.9.2")}]"
        val newest = LinuxReleaseCheck.newestRelease(json)!!
        assertEquals("v1.10.0", newest.release.tag)
        assertEquals("https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/v1.10.0", newest.page)
    }

    @Test
    fun `drafts, release candidates, old previews and foreign pages are never offered`() {
        val json = "[${release("v1.9.0", draft = true)},${release("v1.8.0-rc.1", prerelease = true)},${release("preview-40")}," +
            "${release("v1.8.1", page = "https://evil.example/x")},${release("v1.7.0")}]"
        assertEquals("v1.7.0", LinuxReleaseCheck.newestRelease(json)!!.release.tag)
    }

    @Test
    fun `an answer that is no release list, or has only previews, gives nothing`() {
        assertNull(LinuxReleaseCheck.newestRelease("""{"message":"rate limited"}"""))
        assertNull(LinuxReleaseCheck.newestRelease("[]"))
        assertNull(LinuxReleaseCheck.newestRelease("[${release("preview-39")}]"))
    }

    @Test
    fun `each install is offered its own package with the checksum of the same release`() {
        for ((install, name) in listOf(
            LinuxInstall.Standard(File("/home/u/.local/opt/delos-linux")) to "delos-linux-1.8.0-x86_64.tar.gz",
            LinuxInstall.Flatpak to "delos-linux-1.8.0-x86_64.flatpak",
            LinuxInstall.Arch to "delos-linux-1.8.0-1-x86_64.pkg.tar.zst",
        )) {
            val candidate = assertIs<CheckResult.Available>(check(install)).candidate
            assertEquals(name, candidate.apkName)
            assertEquals("https://github.com/DELOS-STREAM/DELOS-linux/releases/download/v1.8.0/$name", candidate.apkUrl)
            assertEquals(sha, candidate.sha256)
            assertNull(candidate.pageUrl)
        }
    }

    @Test
    fun `an install the updater does not know is offered the release page, without asking for checksums`() {
        val candidate = assertIs<CheckResult.Available>(check(null)).candidate
        assertEquals("https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/v1.8.0", candidate.pageUrl)
        assertEquals(listOf(LinuxReleaseCheck.RELEASES_URL), requests)
    }

    @Test
    fun `a newer release without the package or its checksum line has no download`() {
        sums = "$sha  delos-linux-1.8.0-x86_64.flatpak"
        assertIs<CheckResult.NoDownload>(check(LinuxInstall.Arch))
        list = "[${release("v1.8.0", assets = listOf("delos-linux-1.8.0-x86_64.tar.gz"))}]"
        assertIs<CheckResult.NoDownload>(check(LinuxInstall.Standard(File("/x"))))
    }

    @Test
    fun `the installed or an older version is up to date and nothing else is fetched`() {
        assertIs<CheckResult.UpToDate>(check(LinuxInstall.Flatpak, version = "1.8.0"))
        assertEquals(listOf(LinuxReleaseCheck.RELEASES_URL), requests)
    }
}
