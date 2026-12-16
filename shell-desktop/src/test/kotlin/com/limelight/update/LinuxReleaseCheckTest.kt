package com.limelight.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LinuxReleaseCheckTest {
    private fun release(tag: String, draft: Boolean = false, prerelease: Boolean = false,
                        page: String = "https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/$tag") =
        """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"html_url":"$page","body":"notes of $tag"}"""

    @Test
    fun `the newest version wins whatever the list order, compared as versions`() {
        val json = "[${release("v1.7.0")},${release("v1.10.0")},${release("v1.9.2")}]"
        val newest = LinuxReleaseCheck.newestRelease(json)!!
        assertEquals("v1.10.0", newest.tag)
        assertEquals("https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/v1.10.0", newest.page)
    }

    @Test
    fun `drafts, release candidates, old previews and foreign pages are never offered`() {
        val json = "[${release("v1.9.0", draft = true)},${release("v1.8.0-rc.1", prerelease = true)},${release("preview-40")}," +
            "${release("v1.8.1", page = "https://evil.example/x")},${release("v1.7.0")}]"
        assertEquals("v1.7.0", LinuxReleaseCheck.newestRelease(json)!!.tag)
    }

    @Test
    fun `an answer that is no release list, or has only previews, gives nothing`() {
        assertNull(LinuxReleaseCheck.newestRelease("""{"message":"rate limited"}"""))
        assertNull(LinuxReleaseCheck.newestRelease("[]"))
        assertNull(LinuxReleaseCheck.newestRelease("[${release("preview-39")}]"))
    }
}
