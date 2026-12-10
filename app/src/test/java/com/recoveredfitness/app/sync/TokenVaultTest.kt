package com.recoveredfitness.app.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TokenVaultTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    /** Same AES-GCM layout as the Keystore cipher, with a software key because Robolectric has no AndroidKeyStore. */
    private class SoftCipher(private val key: ByteArray = ByteArray(32).also(SecureRandom()::nextBytes)) : SecretCipher {
        override fun encrypt(plain: ByteArray): ByteArray { val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")) }; return c.iv + c.doFinal(plain) }
        override fun decrypt(sealed: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, 12)); doFinal(sealed, 12, sealed.size - 12) }
    }

    @Test fun `tokens are stored only as ciphertext and read back`() {
        context.getSharedPreferences("sync_tokens", Context.MODE_PRIVATE).edit().clear().commit()
        val vault = TokenVault(context, SoftCipher())
        vault.accessToken = "secret-access-token"; vault.refreshToken = "secret-refresh-token"
        assertEquals("secret-access-token", vault.accessToken); assertEquals("secret-refresh-token", vault.refreshToken)
        val raw = context.getSharedPreferences("sync_tokens", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse(raw.contains("secret")); assertFalse(android.util.Base64.decode(raw.split(", ")[0], 0).decodeToString().contains("secret"))
        vault.accessToken = null; assertNull(vault.accessToken)
    }

    @Test fun `unreadable ciphertext reads as signed out instead of crashing`() {
        context.getSharedPreferences("sync_tokens", Context.MODE_PRIVATE).edit().clear().commit()
        TokenVault(context, SoftCipher()).accessToken = "t"
        assertNull(TokenVault(context, SoftCipher()).accessToken) // a different key, as after a lost keystore
        TokenVault(context, SoftCipher()).clear()
    }
}
