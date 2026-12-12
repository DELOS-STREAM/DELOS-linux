@file:JvmName("PsRemoteAndroid")
package com.limelight.ps.remote

import android.net.ConnectivityManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.limelight.ps.PsRoutes
import com.limelight.shell.platform.Context
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/*
 * What internet play needs of Android (the rest of ps/remote is shared with DELOS for Linux, whose twin is
 * shell-desktop's ps/remote/PsRemotePlatform.kt).
 */

/** Makes internet play PsConnection's route off this network and PsRoutes.metered Android's check (call once at start). */
fun registerInternetPlay() {
    PsRoutes.internet = PsRemotePlay
    PsRoutes.metered = ::meteredNetwork
}

/** Whether the network Android uses now is metered (PsRoutes.metered): mobile data, a hotspot that says so. */
private fun meteredNetwork(context: Context): Boolean =
    runCatching { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true }.getOrDefault(false)

/** How the PSN token record is sealed at rest on Android: the Keystore ([PsnKeystoreSeal]). */
@Suppress("UNUSED_PARAMETER")
internal fun platformSeal(context: Context): PsnSeal = PsnKeystoreSeal

/**
 * AES-GCM with a non-exportable key in the Android Keystore. No user authentication: a stream start must not ask for a fingerprint.
 * The sealed form is the IV's length, the IV, then the ciphertext with its tag.
 */
object PsnKeystoreSeal : PsnSeal {
    private const val ALIAS = "delos_psn_tokens"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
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
}
