package ir.saba.insurancedisk

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Local app lock. The PIN itself is never stored; only a random salt and a
 * SHA-256 digest are kept in private preferences. The lock is checked on a cold
 * start so navigating between screens does not interrupt data entry.
 */
internal object AppLock {
    private const val PREFS = "sura_app_lock"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SALT = "salt"
    private const val KEY_HASH = "hash"

    @Volatile private var unlockedThisProcess = false

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false)

    fun needsUnlock(context: Context): Boolean =
        isEnabled(context) && !unlockedThisProcess

    fun setPin(context: Context, pin: String) {
        require(pin.matches(Regex("[0-9]{4,8}"))) { "رمز باید ۴ تا ۸ رقم باشد." }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, true)
            .putString(KEY_SALT, salt.joinToString("") { "%02x".format(it) })
            .putString(KEY_HASH, hash(salt, pin))
            .apply()
        unlockedThisProcess = true
    }

    fun disable(context: Context, currentPin: String): Boolean {
        if (!verify(context, currentPin)) return false
        prefs(context).edit().clear().apply()
        unlockedThisProcess = true
        return true
    }

    fun verify(context: Context, pin: String): Boolean {
        val prefs = prefs(context)
        val salt = prefs.getString(KEY_SALT, null)?.hexBytes() ?: return false
        val expected = prefs.getString(KEY_HASH, null) ?: return false
        val actual = hash(salt, pin)
        val equal = MessageDigest.isEqual(
            expected.toByteArray(Charsets.US_ASCII),
            actual.toByteArray(Charsets.US_ASCII)
        )
        if (equal) unlockedThisProcess = true
        return equal
    }

    fun markUnlocked() {
        unlockedThisProcess = true
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun hash(salt: ByteArray, pin: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(salt + pin.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun String.hexBytes(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
