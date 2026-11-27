package com.bedtimeguardian.core.data

import com.bedtimeguardian.core.data.snapshot.KeystoreSnapshotSigner
import com.bedtimeguardian.core.data.snapshot.SnapshotSigningUnavailableException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric 不提供完整的 AndroidKeyStore HMAC 实现。
 * 这里验证两种可接受结果：要么正常签名/校验，要么明确抛降级异常（绝不返回未签名结果）。
 * 真机上的正常签名路径由 androidTest 中的 KeystoreSnapshotSignerInstrumentedTest 覆盖。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class KeystoreSnapshotSignerTest {

    @Test
    fun `signing either works or fails closed`() {
        val signer = KeystoreSnapshotSigner("test_alias_${System.nanoTime()}")
        val payload = """{"planDay":"2026-11-24","graceMinutes":5}"""

        val signature = try {
            signer.sign(payload)
        } catch (e: SnapshotSigningUnavailableException) {
            return
        }

        assertTrue(signature.isNotEmpty())
        assertTrue(signer.verify(payload, signature))
        assertFalse(signer.verify(payload + "x", signature))
        assertFalse(signer.verify(payload, "tampered"))
    }
}
