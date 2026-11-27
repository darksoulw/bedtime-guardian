package com.bedtimeguardian.core.data.snapshot

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

interface SnapshotSigner {
    fun sign(payload: String): String

    fun verify(payload: String, signature: String): Boolean
}

class SnapshotTamperedException(planDay: String) :
    IllegalStateException("snapshot signature mismatch for $planDay")

class SnapshotSigningUnavailableException(cause: Throwable? = null) :
    IllegalStateException("snapshot signing key unavailable", cause)

/**
 * 使用 Android Keystore 中的 HMAC-SHA256 密钥对快照签名。
 * 密钥不可用时抛 SnapshotSigningUnavailableException，由调用方进入降级而不是放行。
 */
class KeystoreSnapshotSigner(
    private val alias: String = DEFAULT_ALIAS,
) : SnapshotSigner {

    override fun sign(payload: String): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(loadOrCreateKey())
        val bytes = mac.doFinal(payload.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    override fun verify(payload: String, signature: String): Boolean {
        val expected = sign(payload)
        return constantTimeEquals(expected, signature)
    }

    private fun loadOrCreateKey(): SecretKey {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry
            if (existing != null) return existing.secretKey

            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, ANDROID_KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
                )
                    .setKeySize(256)
                    .build(),
            )
            return generator.generateKey()
        } catch (t: Throwable) {
            throw SnapshotSigningUnavailableException(t)
        }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }

    companion object {
        const val DEFAULT_ALIAS = "bedtime_guardian_snapshot_hmac_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val ALGORITHM = "HmacSHA256"
    }
}
