// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*

class LauncherTest {
    @Test fun portableLauncherPreservesPathsAndArgumentsWithSpaces() = withImage { root, launcher ->
        checkLaunch(root, launcher.toString())
    }

    @Test fun usrBinAbsoluteSymlinkResolvesBundledRuntime() = withImage { root, launcher ->
        val link = root.resolve("usr/bin/delos-linux-preview")
        Files.createDirectories(link.parent)
        Files.createSymbolicLink(link, launcher)
        checkLaunch(root, link.toString())
    }

    @Test fun relativeSymlinkChainResolvesBundledRuntime() = withImage { root, launcher ->
        val link = root.resolve("usr/bin/delos-linux-preview")
        Files.createDirectories(link.parent)
        Files.createSymbolicLink(link.parent.resolve("delos-link"), link.parent.relativize(launcher))
        Files.createSymbolicLink(link, Path.of("delos-link"))
        checkLaunch(root, link.toString())
    }

    @Test fun pathLaunchFromAnUnrelatedDirectoryResolvesBundledRuntime() = withImage { root, launcher ->
        val link = root.resolve("usr/bin/delos-linux-preview")
        Files.createDirectories(link.parent)
        Files.createSymbolicLink(link, launcher)
        checkLaunch(root, "bash", "-c", "exec delos-linux-preview \"\$@\"", "launcher-test")
    }

    @Test fun incompleteBundleStillFailsClearly() = withImage { root, launcher ->
        Files.delete(root.resolve("opt/DELOS image/lib/runtime/bin/java"))
        val process = ProcessBuilder(launcher.toString()).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(127, process.waitFor())
        assertContains(output, "DELOS bundled runtime is incomplete under ${root.resolve("opt/DELOS image")}")
    }

    @Test fun gameModeGetsTheNonReparentingFocusWorkaroundAndTheDesktopDoesNot() = withImage { root, launcher ->
        Files.writeString(root.resolve("opt/DELOS image/lib/runtime/bin/java"), "#!/usr/bin/env bash\nprintf 'WM=%s\\n' \"\${_JAVA_AWT_WM_NONREPARENTING:-}\"\n")
        fun wm(vararg env: Pair<String, String>): String {
            val process = ProcessBuilder(launcher.toString()).redirectErrorStream(true).apply {
                environment().remove("_JAVA_AWT_WM_NONREPARENTING")
                environment().remove("GAMESCOPE_WAYLAND_DISPLAY")
                environment().remove("XDG_CURRENT_DESKTOP")
                env.forEach { (k, v) -> environment()[k] = v }
            }.start()
            return process.inputStream.bufferedReader().readText().trim().also { assertEquals(0, process.waitFor()) }
        }
        assertEquals("WM=1", wm("XDG_CURRENT_DESKTOP" to "gamescope"))
        assertEquals("WM=1", wm("GAMESCOPE_WAYLAND_DISPLAY" to "gamescope-0"))
        assertEquals("WM=", wm("XDG_CURRENT_DESKTOP" to "KDE"))
    }

    private fun checkLaunch(root: Path, vararg command: String) {
        val args = listOf("--render", "a path with spaces.png", "literal-\$argument")
        val process = ProcessBuilder(command.toList() + args).directory(root.toFile()).redirectErrorStream(true).apply {
            environment()["PATH"] = "${root.resolve("usr/bin")}:${System.getenv("PATH")}"
        }.start()
        val output = process.inputStream.bufferedReader().readLines()
        assertEquals(0, process.waitFor(), output.joinToString("\n"))
        val app = root.resolve("opt/DELOS image/lib/app")
        assertContains(output, "-Dcompose.application.resources.dir=$app/resources")
        assertEquals("$app/*", output[output.indexOf("-cp") + 1])
        assertEquals(args, output.takeLast(args.size))
    }

    private fun withImage(block: (Path, Path) -> Unit) {
        val root = Files.createTempDirectory("delos launcher test ").toRealPath()
        try {
            val app = root.resolve("opt/DELOS image")
            val launcher = app.resolve("bin/delos-linux-preview")
            Files.createDirectories(launcher.parent)
            Files.createDirectories(app.resolve("lib/app/resources"))
            val java = app.resolve("lib/runtime/bin/java")
            Files.createDirectories(java.parent)
            Files.writeString(java, "#!/usr/bin/env bash\nprintf '%s\\n' \"\$@\"\n")
            java.toFile().setExecutable(true)
            Files.copy(Path.of("package/linux/delos-linux-preview.sh"), launcher)
            launcher.toFile().setExecutable(true)
            block(root, launcher)
        } finally { root.toFile().deleteRecursively() }
    }
}
