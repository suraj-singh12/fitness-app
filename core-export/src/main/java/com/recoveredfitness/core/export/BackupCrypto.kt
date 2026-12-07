package com.recoveredfitness.core.export

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Passphrase-encrypted backup container (ADR 0012). Layout, all integers big endian:
 * `"RFBK"` | version(1) | kdf id(1, 1 = PBKDF2-HMAC-SHA256) | iterations(4) | salt(16) | nonce(12) | AES-256-GCM(gzip(payload)) with tag.
 * The header is authenticated as GCM associated data, so altering iterations, salt or nonce makes decryption fail.
 */
object BackupCrypto {
    const val DEFAULT_ITERATIONS = 600_000
    const val MIN_ITERATIONS = 1_000
    /** About three times the default. The header is authenticated only after the key is derived, so the accepted ceiling bounds the work a crafted file can cause. */
    const val MAX_ITERATIONS = 2_000_000
    const val MIN_PASSPHRASE_LENGTH = 8
    const val MAX_PAYLOAD_BYTES = 256L * 1024 * 1024
    private const val MAGIC = "RFBK"; private const val VERSION = 1; private const val KDF_PBKDF2_SHA256 = 1
    private const val HEADER_SIZE = 4 + 1 + 1 + 4 + 16 + 12
    private val random = SecureRandom()

    private fun key(passphrase: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        try { return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES") } finally { spec.clearPassword() }
    }

    fun encrypt(payload: ByteArray, passphrase: CharArray, iterations: Int = DEFAULT_ITERATIONS): ByteArray {
        if (passphrase.size < MIN_PASSPHRASE_LENGTH) throw BackupException("passphrase must have at least $MIN_PASSPHRASE_LENGTH characters")
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "iterations out of range" }
        val salt = ByteArray(16).also(random::nextBytes); val nonce = ByteArray(12).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_SIZE).put(MAGIC.toByteArray(Charsets.US_ASCII)).put(VERSION.toByte()).put(KDF_PBKDF2_SHA256.toByte()).putInt(iterations).put(salt).put(nonce).array()
        val compressed = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(payload) } }.toByteArray()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(passphrase, salt, iterations), GCMParameterSpec(128, nonce)); updateAAD(header) }
        return header + cipher.doFinal(compressed)
    }

    fun decrypt(container: ByteArray, passphrase: CharArray): ByteArray {
        if (container.size < HEADER_SIZE + 16) throw BackupException("backup file is too short")
        val buf = ByteBuffer.wrap(container)
        val magic = ByteArray(4).also(buf::get)
        if (String(magic, Charsets.US_ASCII) != MAGIC) throw BackupException("not a Recovered Fitness backup")
        val version = buf.get().toInt(); val kdf = buf.get().toInt()
        if (version != VERSION || kdf != KDF_PBKDF2_SHA256) throw BackupException("unsupported backup version $version / kdf $kdf")
        val iterations = buf.int
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw BackupException("backup declares an unreasonable iteration count")
        val salt = ByteArray(16).also(buf::get); val nonce = ByteArray(12).also(buf::get)
        val compressed = try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, key(passphrase, salt, iterations), GCMParameterSpec(128, nonce)); updateAAD(container, 0, HEADER_SIZE)
                doFinal(container, HEADER_SIZE, container.size - HEADER_SIZE)
            }
        } catch (e: GeneralSecurityException) { throw BackupException("wrong passphrase or damaged backup", e) }
        return try {
            GZIPInputStream(ByteArrayInputStream(compressed)).use { gz ->
                val out = ByteArrayOutputStream(); val chunk = ByteArray(64 * 1024); var total = 0L
                while (true) { val n = gz.read(chunk); if (n < 0) break; total += n; if (total > MAX_PAYLOAD_BYTES) throw BackupException("backup payload exceeds the size limit"); out.write(chunk, 0, n) }
                out.toByteArray()
            }
        } catch (e: java.io.IOException) { throw BackupException("backup payload is damaged", e) }
    }

    /** Encrypts a full export. */
    fun backup(data: FullExportData, passphrase: CharArray, iterations: Int = DEFAULT_ITERATIONS): ByteArray = encrypt(FullExport.write(data).toByteArray(Charsets.UTF_8), passphrase, iterations)

    fun restore(container: ByteArray, passphrase: CharArray): FullExportData = FullExport.read(String(decrypt(container, passphrase), Charsets.UTF_8))
}
