package com.limelight.shell.platform

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/**
 * DELOS for Linux reads the shell's text from tables that shell-desktop/gen_strings.py makes from these resources.
 * This test runs the generator and checks every string, plural (0, 1, 2, 5, 21) and array in all ten languages
 * against what Android itself returns, so the desktop shows exactly the Android text.
 */
@Config(sdk = [33])
@RunWith(RobolectricTestRunner::class)
class DesktopStringsParityTest {
    private val qualifiers = mapOf(
        "en" to "en", "cs" to "cs", "de" to "de", "es" to "es", "fr" to "fr", "ja" to "ja", "ko" to "ko",
        "pt-BR" to "pt-rBR", "uk" to "uk", "zh-CN" to "zh-rCN",
    )

    @Test
    fun everyTextMatchesAndroid() {
        val repo = File(System.getProperty("user.dir")!!).let { if (File(it, "shell-desktop").isDirectory) it else it.parentFile }
        val out = Files.createTempDirectory("desktop-strings").toFile()
        val run = ProcessBuilder("python3", "$repo/shell-desktop/gen_strings.py", "--res", "$repo/app/src/main/res", "--out", out.path)
            .redirectErrorStream(true).start()
        val log = run.inputStream.bufferedReader().readText()
        check(run.waitFor() == 0) { "gen_strings.py failed: $log" }
        fun table(tag: String) = JSONObject(File(out, "resources/delos/strings/$tag.json").readText())
        val en = table("en")
        val mismatches = mutableListOf<String>()
        var compared = 0
        for ((tag, qualifier) in qualifiers) {
            RuntimeEnvironment.setQualifiers(qualifier)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val res = context.resources
            val pkg = context.packageName
            val own = table(tag)
            fun section(name: String, key: String): Any? =
                own.optJSONObject(name)?.opt(key) ?: en.getJSONObject(name).get(key)

            for (name in en.getJSONObject("strings").keys().asSequence().toList()) {
                val android = res.getString(res.getIdentifier(name, "string", pkg))
                val desktop = section("strings", name) as String
                compared++
                if (android != desktop) mismatches += "$tag string $name: android=${android.quoted()} desktop=${desktop.quoted()}"
            }
            for (name in en.getJSONObject("plurals").keys().asSequence().toList()) {
                val forms = section("plurals", name) as JSONObject
                val id = res.getIdentifier(name, "plurals", pkg)
                for (n in listOf(0, 1, 2, 5, 21)) {
                    val android = res.getQuantityString(id, n)
                    val desktop = forms.optString(PluralRules.category(tag, n), null) ?: forms.getString("other")
                    compared++
                    if (android != desktop) mismatches += "$tag plural $name[$n]: android=${android.quoted()} desktop=${desktop.quoted()}"
                }
            }
            for (name in en.getJSONObject("arrays").keys().asSequence().toList()) {
                val android = res.getStringArray(res.getIdentifier(name, "array", pkg)).toList()
                val json = section("arrays", name) as org.json.JSONArray
                val desktop = List(json.length(), json::getString)
                compared++
                if (android != desktop) mismatches += "$tag array $name: android=$android desktop=$desktop"
            }
        }
        out.deleteRecursively()
        if (mismatches.isNotEmpty()) {
            fail("${mismatches.size} of $compared texts differ:\n" + mismatches.take(30).joinToString("\n"))
        }
    }

    private fun String.quoted() = "\"" + replace("\n", "\\n") + "\""
}
