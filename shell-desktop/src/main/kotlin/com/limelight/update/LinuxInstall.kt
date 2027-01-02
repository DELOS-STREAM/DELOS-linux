package com.limelight.update

import java.io.File

/**
 * How this DELOS for Linux was installed, which release file updates it and the commands that install that file (docs/UPDATES.md,
 * "DELOS for Linux"). The same three ways as the DELOS installer (`delos-installer.sh`): the standard package in the home folder,
 * the Flatpak and the Arch package. Pure: the commands run in [LinuxPackageInstaller].
 */
internal sealed class LinuxInstall {
    /** The release file of [version] (`1.8.0`) that updates this install. */
    abstract fun matches(name: String, version: String): Boolean

    /** The commands that install [file] (each a process; the next runs only when one succeeds) with [work] as a scratch folder. */
    abstract fun installCommands(file: File, work: File): List<List<String>>

    /** The command that starts the installed DELOS again. */
    abstract val relaunch: List<String>

    /** Whether the system asks for the user's password while installing. */
    open val asksPassword: Boolean get() = false

    /**
     * The standard package in [root] (`~/.local/opt/delos-linux`): the release's `tar.gz` is unpacked and its own `install-user.sh`
     * swaps it in, as the installer does, so the running DELOS keeps its open files until it starts again.
     */
    data class Standard(val root: File) : LinuxInstall() {
        override fun matches(name: String, version: String) = name == "delos-linux-$version-x86_64.tar.gz"

        override fun installCommands(file: File, work: File) = listOf(
            listOf("tar", "-xzf", file.path, "-C", work.path),
            // The archive holds one folder, the app bundle; its install-user.sh installs it into ~/.local/opt/delos-linux
            listOf("bash", "-c", "root=\$(find \"\$1\" -mindepth 1 -maxdepth 1 -type d -print -quit) && exec bash \"\$root/install-user.sh\" \"\$root\" </dev/null",
                "install", work.path),
        )

        override val relaunch get() = listOf("setsid", "-f", File(root, "bin/delos-linux").path)
    }

    /** The Flatpak: the bundle is installed again by the host's flatpak (the data stays), from inside the sandbox through flatpak-spawn. */
    data object Flatpak : LinuxInstall() {
        const val ID = "io.github.delos_stream.Delos"

        override fun matches(name: String, version: String) = name == "delos-linux-$version-x86_64.flatpak"

        override fun installCommands(file: File, work: File) =
            listOf(listOf("flatpak-spawn", "--host", "flatpak", "install", "--user", "-y", "--reinstall", "--bundle", file.path),
                // The sandbox does not reach Steam's artwork (SteamArt does it for the others): the new bundle's installer renews it on the
                // host. DELOS is installed by then, whatever becomes of this
                listOf("sh", "-c", "flatpak-spawn --host sh -c \"\$1\" || true", "art", REFRESH_ART))

        private const val REFRESH_ART = "exec bash \"\$(flatpak info --user --show-location $ID)/files/lib/delos/delos-installer.sh\" --refresh-art"

        override val relaunch get() = listOf("flatpak-spawn", "--host", "flatpak", "run", ID)
    }

    /** The Arch package (`/opt/delos-linux`): pacman installs it as root; pkexec asks for the password in the system's own window. */
    data object Arch : LinuxInstall() {
        override fun matches(name: String, version: String) = Regex("delos-linux-${Regex.escape(version)}-[0-9]+-x86_64\\.pkg\\.tar\\.zst").matches(name)

        override fun installCommands(file: File, work: File) = listOf(listOf("pkexec", "pacman", "-U", "--noconfirm", file.path))

        override val relaunch get() = listOf("setsid", "-f", "/usr/bin/delos-linux")

        override val asksPassword get() = true
    }

    companion object {
        /** A release file's name as the updater accepts it: no path, no leading dot. */
        val FILE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}\\.(tar\\.gz|flatpak|pkg\\.tar\\.zst)")

        /** The largest release file the updater downloads (the 1.7.0 Flatpak is 188 MB). */
        const val MAX_BYTES = 600L * 1024 * 1024

        /** pkexec's exit codes when the user closes its password window or does not give it. */
        val ABORTED_EXITS = setOf(126, 127)

        /**
         * The install of the running DELOS: the Flatpak when [env] says so; else by where the app bundle is ([appRoot], the folder above
         * `lib/app`): the standard package in [home]'s `.local/opt/delos-linux`, the Arch package in `/opt/delos-linux`; null for anything
         * else (a development run, an unpacked archive elsewhere), which is offered with its release page. Only x86-64 has packages.
         */
        fun detect(env: Map<String, String>, appRoot: File?, home: File, arch: String): LinuxInstall? {
            if (arch != "amd64" && arch != "x86_64") return null
            if (env["FLATPAK_ID"] == Flatpak.ID) return Flatpak
            val root = appRoot?.let { runCatching { it.canonicalFile }.getOrNull() } ?: return null
            if (root == runCatching { File(home, ".local/opt/delos-linux").canonicalFile }.getOrNull()) return Standard(root)
            if (root == File("/opt/delos-linux")) return Arch
            return null
        }

        /** The app bundle of the running DELOS: the launcher points Skiko at its `lib/app` folder. */
        fun appRoot(skikoLibraryPath: String?): File? = skikoLibraryPath?.let { File(it).parentFile?.parentFile }
    }
}
