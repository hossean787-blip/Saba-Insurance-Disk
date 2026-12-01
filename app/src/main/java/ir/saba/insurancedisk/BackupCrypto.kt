package ir.saba.insurancedisk

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-GCM encryption of automatic backups with a key held by Android Keystore.
 * The key never leaves secure hardware/software storage, and the format has a
 * magic header so a manual restore can detect an encrypted file.
 */
internal object BackupCrypto {
    private const val MAGIC = "SURABK1"
    private const val ALIAS = "sura_auto_backup_key"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun isEncrypted(bytes: ByteArray): Boolean =
        bytes.size > MAGIC.length + IV_BYTES &&
            String(bytes, 0, MAGIC.length, Charsets.US_ASCII) == MAGIC

    fun encrypt(bytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        require(iv.size == IV_BYTES) { "طول IV نامعتبر است." }
        val encrypted = cipher.doFinal(bytes)
        return MAGIC.toByteArray(Charsets.US_ASCII) + iv + encrypted
    }

    fun decrypt(bytes: ByteArray): ByteArray {
        require(isEncrypted(bytes)) { "فایل پشتیبان رمزنگاری‌شده نیست." }
        val iv = bytes.copyOfRange(MAGIC.length, MAGIC.length + IV_BYTES)
        val data = bytes.copyOfRange(MAGIC.length + IV_BYTES, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(data)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}
