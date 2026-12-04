package com.limelight.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LinuxReleaseCheckTest {
    private fun release(tag: String, draft: Boolean = false, page: String = "https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/$tag") =
        """{"tag_name":"$tag","draft":$draft,"prerelease":true,"html_url":"$page","body":"notes of $tag"}"""

    @Test
    fun `the newest preview wins whatever the list order`() {
        val json = "[${release("preview-31")},${release("preview-33")},${release("preview-32")}]"
        val newest = LinuxReleaseCheck.newestPreview(json)!!
        assertEquals(33, newest.number)
        assertEquals("https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-33", newest.page)
    }

    @Test
    fun `drafts, other tags and foreign pages are never offered`() {
        val json = "[${release("preview-40", draft = true)},${release("v1.6.3")},${release("preview-41", page = "https://evil.example/x")},${release("preview-32")}]"
        assertEquals(32, LinuxReleaseCheck.newestPreview(json)!!.number)
    }

    @Test
    fun `an answer that is no release list gives nothing`() {
        assertNull(LinuxReleaseCheck.newestPreview("""{"message":"rate limited"}"""))
        assertNull(LinuxReleaseCheck.newestPreview("[]"))
    }
}
