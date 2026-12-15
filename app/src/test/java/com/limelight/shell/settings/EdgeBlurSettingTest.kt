package com.limelight.shell.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings → Appearance → Edge blur: what the row writes is in the profile's file, a new start reads it, another profile keeps its own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EdgeBlurSettingTest {
    private fun profile(name: String) = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences(name, Context.MODE_PRIVATE).also { it.edit().clear().commit() }

    @Test
    fun aChoiceIsSavedInTheProfileAndReadAtTheNextStart() {
        val prefs = profile("ui_profile_edge_blur_a")
        val store = AppearanceStore { prefs }
        store.update { it.copy(edgeBlur = EdgeBlur.STRONG) }
        assertEquals(EdgeBlur.STRONG, store.appearance.value.edgeBlur)
        assertEquals("STRONG", prefs.getString("ui_edge_blur", null))
        assertEquals(EdgeBlur.STRONG, AppearanceStore { prefs }.appearance.value.edgeBlur)
        store.update { it.copy(edgeBlur = EdgeBlur.OFF) }
        assertEquals(EdgeBlur.OFF, AppearanceStore { prefs }.appearance.value.edgeBlur)
    }

    @Test
    fun switchingProfilesReadsEachOnesOwnChoice() {
        val first = profile("ui_profile_edge_blur_b")
        val second = profile("ui_profile_edge_blur_c")
        var current = first
        val store = AppearanceStore { current }
        store.update { it.copy(edgeBlur = EdgeBlur.OFF) }
        current = second
        store.reload()
        assertEquals(EdgeBlur.SOFT, store.appearance.value.edgeBlur)
        current = first
        store.reload()
        assertEquals(EdgeBlur.OFF, store.appearance.value.edgeBlur)
    }
}
