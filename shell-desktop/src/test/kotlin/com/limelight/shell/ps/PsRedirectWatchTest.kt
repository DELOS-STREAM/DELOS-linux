package com.limelight.shell.ps

import com.limelight.ps.PsOAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The desktop PSN sign-in takes Sony's redirect from the clipboard: only a new copy of the redirect counts. */
class PsRedirectWatchTest {
    private val redirect = "${PsOAuth.REDIRECT}?code=v3.AbC%2Bd&cid=1"

    @Test
    fun aNewCopyOfTheRedirectGivesItsDecodedCode() {
        assertEquals("v3.AbC+d", PsRedirectWatch("something else").code("  $redirect\n"))
    }

    @Test
    fun theAddressThatWasThereBeforeTheSignInIsIgnored() {
        assertNull(PsRedirectWatch(redirect).code(redirect))
    }

    @Test
    fun otherTextAndAnEmptyClipboardAreIgnored() {
        val watch = PsRedirectWatch(null)
        assertNull(watch.code(null))
        assertNull(watch.code("https://example.com/remoteplay/redirect?code=stolen"))
        assertNull(watch.code(PsOAuth.REDIRECT))
    }
}
