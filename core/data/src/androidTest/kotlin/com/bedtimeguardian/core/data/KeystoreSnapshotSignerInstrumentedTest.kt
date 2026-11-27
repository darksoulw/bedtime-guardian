package com.bedtimeguardian.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bedtimeguardian.core.data.snapshot.KeystoreSnapshotSigner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 真机/模拟器上验证 Android Keystore 的 HMAC 签名路径。 */
@RunWith(AndroidJUnit4::class)
class KeystoreSnapshotSignerInstrumentedTest {

    @Test
    fun signsAndVerifiesWithKeystore() {
        val signer = KeystoreSnapshotSigner("instrumented_alias_${System.nanoTime()}")
        val payload = """{"planDay":"2026-11-24","graceMinutes":5}"""

        val signature = signer.sign(payload)

        assertTrue(signature.isNotEmpty())
        assertTrue(signer.verify(payload, signature))
        assertFalse(signer.verify(payload + "x", signature))
        assertFalse(signer.verify(payload, "tampered"))
    }

    @Test
    fun sameAliasReusesKeyAcrossInstances() {
        val alias = "instrumented_shared_${System.nanoTime()}"
        val first = KeystoreSnapshotSigner(alias)
        val second = KeystoreSnapshotSigner(alias)

        assertTrue(second.verify("payload", first.sign("payload")))
    }
}
