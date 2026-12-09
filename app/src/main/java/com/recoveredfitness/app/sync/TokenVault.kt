package com.recoveredfitness.app.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.recoveredfitness.core.sync.TokenStore
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts small secrets. The production implementation is hardware-backed where the device supports it. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(sealed: ByteArray): ByteArray
}

/** AES-256-GCM with a key that never leaves the Android Keystore. Output is `nonce(12) | ciphertext+tag`. */
class KeystoreSecretCipher(private val alias: String = "rf_sync_tokens_v1") : SecretCipher {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }
    override fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return c.iv + c.doFinal(plain)
    }
    override fun decrypt(sealed: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12)) }
        return c.doFinal(sealed, 12, sealed.size - 12)
    }
}

/**
 * Session tokens for the sync server, stored only as ciphertext in app-private preferences (excluded from backup: `allowBackup=false`).
 * A value that cannot be decrypted (key lost after a restore or lock screen reset) reads as null, which forces a new sign-in.
 */
class TokenVault(context: Context, private val cipher: SecretCipher = KeystoreSecretCipher()) : TokenStore {
    private val prefs = context.getSharedPreferences("sync_tokens", Context.MODE_PRIVATE)

    private fun read(name: String): String? {
        val text = prefs.getString(name, null) ?: return null
        return try { String(cipher.decrypt(Base64.decode(text, Base64.NO_WRAP)), Charsets.UTF_8) } catch (e: Exception) { prefs.edit().remove(name).apply(); null }
    }
    private fun write(name: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(name) else putString(name, Base64.encodeToString(cipher.encrypt(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)) }.apply()
    }

    override var accessToken: String? get() = read("access"); set(value) = write("access", value)
    override var refreshToken: String? get() = read("refresh"); set(value) = write("refresh", value)

    internal fun replaceSession(access: String, refresh: String) {
        val sealedAccess = Base64.encodeToString(cipher.encrypt(access.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        val sealedRefresh = Base64.encodeToString(cipher.encrypt(refresh.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        check(prefs.edit().putString("access", sealedAccess).putString("refresh", sealedRefresh).commit()) {
            "Could not save sync credentials"
        }
    }

    fun clear() { prefs.edit().clear().apply() }
}
