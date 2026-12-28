package com.limelight.shell

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.ps.PsRegistError
import com.limelight.ps.remote.PsRemoteStep
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.resultBack
import com.limelight.xbox.XboxConnection
import com.limelight.xbox.XboxVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

/** Nothing a console's failed, lost or ended stream says speaks of a PC, a host or a library, in any language. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ConsoleResultTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun res(language: String): Resources =
        context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }).resources

    /** Every text a console's stream can end with, by what led there; the notices of a poor connection too. */
    private fun texts(res: Resources): Map<String, String> = buildMap {
        fun result(name: String, text: ResultText) {
            put("$name, title", text.title)
            put("$name, sentence", text.sentence)
            put("$name, details", text.details)
        }
        val stages = listOf("wake", "Remote Play session", "video stream", XboxConnection.STAGE_SESSION, XboxConnection.STAGE_WAKE, XboxConnection.STAGE_CONNECTION, XboxVideo.STAGE) +
            PsRemoteStep.entries.map { it.stage }
        for (stage in stages) for (decoder in listOf(false, true)) {
            result("start at $stage", describeConsoleStreamFailure(res, stage, -1, decoder))
            result("PlayStation at $stage", describePlayStationStreamFailure(res, stage, -1, "PS5", decoder))
            result("no picture at $stage", describePlayStationStreamFailure(res, stage, MoonBridge.ML_ERROR_NO_VIDEO_FRAME, "PS5", true))
        }
        for (reason in PsRegistError.entries.map { it.code.toInt() } + 0x80108b99L.toInt())
            result("refusal ${Integer.toHexString(reason)}", describePlayStationStreamFailure(res, "Remote Play session", reason, "PS5"))
        result("lost", describeConsoleStreamFailure(res, null, -1))
        result("no H.264", describeNoH264Decoder(res))
        for (side in PlatformSide.entries - PlatformSide.PC) {
            put("$side without a name", hostClosedToast(res, res.getString(defaultHostName(side))))
            put("$side, back", res.getString(resultBack(side)))
        }
        for (id in listOf(R.string.stream_result_try_again, R.string.stream_result_details, R.string.slow_connection_console_msg, R.string.poor_connection_console_msg,
            R.string.companion_flow_result_title, R.string.companion_flow_problem_title, R.string.companion_flow_reconnect, R.string.companion_shell_lost_console,
            R.string.companion_shell_recovery_console, R.string.companion_shell_step_console, R.string.companion_shell_step_connect,
            R.string.companion_flow_step_video, R.string.companion_shell_step_run)) put(res.getResourceEntryName(id), res.getString(id))
        // The pages and notices of the consoles' own string files
        for (field in R.string::class.java.fields) if (field.name.startsWith("ps_error_") || field.name.startsWith("ps_remote_") || field.name.startsWith("xbox_problem_"))
            put(field.name, res.getString(field.getInt(null)))
    }

    @Test fun noConsoleResultSpeaksOfAPcOrAHost() {
        // zh: 主机 is the word for a console too, so only the words for a computer count there
        val pc = Regex("(?<![\\p{L}])(PCs?|ПК)(?![\\p{Ll}\\p{Lu}])|(?<!\\p{L})(hosts?|hostitel|hôte|хост|computers?|počítač|ordenador|ordinateur|computador|комп)|" +
            "ホスト|パソコン|호스트|컴퓨터|电脑|计算机|librar|knihovn|bibliot|ライブラリ|라이브러리|бібліотек|应用库", RegexOption.IGNORE_CASE)
        val english = texts(res("en"))
        for (language in LANGUAGES) {
            val res = res(language)
            for (id in listOf(R.string.stream_result_connecting, R.string.stream_result_ended, R.string.stream_result_back_to_library))
                assertTrue("$language: the check finds the PC's own text", pc.containsMatchIn(res.getString(id)))
            val texts = texts(res)
            assertEquals(emptyMap<String, String>(), texts.filterValues { pc.containsMatchIn(it) }.mapKeys { "$language ${it.key}" })
            if (language != "en") assertFalse("$language is really read", texts["lost, sentence"] == english["lost, sentence"])
        }
    }

    @Test fun everyLanguageOfTheAppIsWalked() {
        val shipped = File("src/main/res").list()!!.filter { it.startsWith("values-") && File("src/main/res/$it/strings_xbox.xml").exists() }
        assertEquals(shipped.size + 1, LANGUAGES.size)
    }

    @Test fun aConsoleGoesBackToTheStartScreenAndAPcToItsLibrary() {
        assertEquals(R.string.ps_back_to_start, resultBack(PlatformSide.PLAYSTATION))
        assertEquals(R.string.ps_back_to_start, resultBack(PlatformSide.XBOX))
        assertEquals(R.string.stream_result_back_to_library, resultBack(PlatformSide.PC))
        assertEquals(R.string.stream_result_default_pc, defaultHostName(PlatformSide.PC))
    }

    private companion object {
        val LANGUAGES = listOf("en", "cs", "de", "es", "fr", "ja", "ko", "pt-BR", "uk", "zh-CN")
    }
}
