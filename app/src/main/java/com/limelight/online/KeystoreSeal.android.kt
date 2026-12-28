package com.limelight.online

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.limelight.shell.platform.Context
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** How the token record [name] is sealed at rest on Android: a Keystore key of its own ([KeystoreSeal]). The desktop's twin: FileSeal.kt. */
@Suppress("UNUSED_PARAMETER")
internal fun platformSeal(context: Context, name: String): TokenSeal = KeystoreSeal(name)

/**
 * AES-GCM with a non-exportable key in the Android Keystore. No user authentication: a stream start must not ask for a fingerprint.
 * The sealed form is the IV's length, the IV, then the ciphertext with its tag.
 */
internal class KeystoreSeal(name: String) : TokenSeal {
    private val alias = "delos_$name"

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return generator.generateKey()
    }

    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val iv = cipher.iv
        return byteArrayOf(iv.size.toByte()) + iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        val ivLength = sealed[0].toInt()
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 1, ivLength)) }
        return cipher.doFinal(sealed, 1 + ivLength, sealed.size - 1 - ivLength)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
