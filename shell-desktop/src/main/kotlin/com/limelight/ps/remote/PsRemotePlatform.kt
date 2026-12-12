package com.limelight.ps.remote

import com.limelight.shell.platform.Context
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/*
 * What internet play needs of the desktop (Android: ps/remote/PsRemotePlatform.android.kt). DELOS for Linux registers PsRemotePlay
 * itself (PsStreams.install) and reads the metered state from NetworkManager.
 */

/** How the PSN token record is sealed at rest on the desktop: a key file of this user ([PsnFileSeal]). */
internal fun platformSeal(context: Context): PsnSeal = PsnFileSeal(File(context.dataDir, PsnFileSeal.KEY_FILE))

/**
 * AES-GCM with a random 256-bit key in [keyFile], readable by this user only (0600, made so at creation) in DELOS's data directory,
 * next to the preferences that hold the sealed record. A desktop has no Keystore of the Android kind: the key file keeps the tokens
 * out of the preferences, backups and logs as plain text, not from this user's own processes (SECURITY.md). The sealed form is
 * PsnKeystoreSeal's: the IV's length, the IV, then the ciphertext with its tag. A key file that is not 32 bytes throws, so the record
 * counts as signed out.
 */
internal class PsnFileSeal(private val keyFile: File) : PsnSeal {
    private fun key(): SecretKeySpec {
        if (!keyFile.exists()) create()
        val bytes = keyFile.readBytes()
        check(bytes.size == KEY_BYTES) { "the PSN key file has ${bytes.size} bytes" }
        return SecretKeySpec(bytes, "AES")
    }

    private fun create() {
        keyFile.parentFile?.mkdirs()
        val key = ByteArray(KEY_BYTES).also(SecureRandom()::nextBytes)
        try {
            Files.newOutputStream(Files.createFile(keyFile.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))),
                StandardOpenOption.WRITE).use { it.write(key) }
        } catch (_: FileAlreadyExistsException) {
            // Another thread made it first: its key is the one
        }
    }

    @Synchronized
    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val iv = cipher.iv
        return byteArrayOf(iv.size.toByte()) + iv + cipher.doFinal(plain)
    }

    @Synchronized
    override fun open(sealed: ByteArray): ByteArray {
        val ivLength = sealed[0].toInt()
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 1, ivLength)) }
        return cipher.doFinal(sealed, 1 + ivLength, sealed.size - 1 - ivLength)
    }

    companion object {
        const val KEY_FILE = "psn_tokens.key"
        private const val KEY_BYTES = 32
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
