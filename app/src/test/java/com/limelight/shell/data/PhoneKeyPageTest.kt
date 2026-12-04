package com.limelight.shell.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The page a phone opens to send the SteamGridDB key: what it shows and that a device name cannot inject markup. */
@RunWith(RobolectricTestRunner::class)
class PhoneKeyPageTest {
    private fun page(device: String) = PhoneKeyPage(
        ApplicationProvider.getApplicationContext<Context>().resources, device, 30f, 40f, 190f,
        "#0b0f17", "#fbbd44", "#1a1a1a", loadFonts = { "" },
    )

    @Test fun aDeviceNameWithMarkupIsEscaped() {
        val html = page("<script>x</script>&").render(PhoneKeyReceiver.Page.FORM)
        assertFalse(html.contains("<script>x</script>"))
        assertTrue(html.contains("&lt;script&gt;x&lt;/script&gt;&amp;"))
        assertTrue(html.contains("dir=\"ltr\""))
    }

    @Test fun theFormIsGoneOnceTheKeyIsSaved() {
        assertTrue(page("Odin").render(PhoneKeyReceiver.Page.FORM).contains("<form"))
        val saved = page("Odin").render(PhoneKeyReceiver.Page.SAVED)
        assertFalse(saved.contains("<form"))
        assertTrue(saved.contains("id=\"saved\" tabindex=\"-1\" >"))
    }
}
