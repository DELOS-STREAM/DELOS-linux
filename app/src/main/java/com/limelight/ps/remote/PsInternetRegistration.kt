package com.limelight.ps.remote

import com.limelight.ps.PsConstants
import com.limelight.ps.PsRegistrationRequest
import com.limelight.ps.PsTarget
import com.limelight.ps.RpCrypt
import com.limelight.ps.u

/**
 * The registration made at every internet connection (docs/research/ps-remote-play-internet.md, 9.9): the LAN request of 3.4 with
 * another bright and aeropause, no PIN, and the client's LAN address as `HOST`. [customData1] is what the console published
 * (9.5), [data1] and [data2] the values sent with the start command.
 */
class PsInternetRegistrationRequest(
    target: PsTarget,
    accountId: ByteArray,
    private val customData1: ByteArray,
    private val data1: ByteArray,
    private val data2: ByteArray,
    private val clientAddress: String,
    ambassador: ByteArray = random(16),
) : PsRegistrationRequest(target, accountId, 0, ambassador) {
    init {
        require(customData1.size == 16 && data1.size == 16 && data2.size == 16) { "customData1, data1 and data2 are 16 bytes" }
        require(!target.pre10) { "internet registration needs PS4 10.0 or PS5" }
    }

    override val crypt: RpCrypt by lazy { RpCrypt(target, bright(target, customData1, data1, data2, key0Off), ambassador.copyOf()) }

    override val hostHeader: String get() = clientAddress

    override fun aeropause(): ByteArray = aeropause(target, ambassador, key1Off)

    companion object {
        /** E (9.9): RP-crypt encryption of customData1 at counter 0, with bright = data1 and ambassador = data2. */
        fun encryptedCustomData1(target: PsTarget, customData1: ByteArray, data1: ByteArray, data2: ByteArray): ByteArray =
            RpCrypt(target, data1.copyOf(), data2.copyOf()).encrypt(0, customData1)

        /** bright[i] = KEYS_0[i·32 + key0Off] XOR E[i]. */
        fun bright(target: PsTarget, customData1: ByteArray, data1: ByteArray, data2: ByteArray, key0Off: Int): ByteArray {
            val e = encryptedCustomData1(target, customData1, data1, data2)
            val table = if (target.ps5) PsConstants.KEYS_0_PS5 else PsConstants.KEYS_0_PS4
            return ByteArray(16) { i -> (u(table[i * 32 + key0Off]) xor u(e[i])).toByte() }
        }

        /** aeropause[i] = ((amb[i] − i + w) mod 256) XOR KEYS_1[i·32 + key1Off]; w = +0x2B (PS5), −0x29 (PS4). */
        fun aeropause(target: PsTarget, ambassador: ByteArray, key1Off: Int): ByteArray {
            val table = if (target.ps5) PsConstants.KEYS_1_PS5 else PsConstants.KEYS_1_PS4
            val w = if (target.ps5) 0x2B else -0x29
            return ByteArray(16) { i -> (((u(ambassador[i]) - i + w) and 0xFF) xor u(table[i * 32 + key1Off])).toByte() }
        }

        private fun random(n: Int) = ByteArray(n).also { java.security.SecureRandom().nextBytes(it) }
    }
}
