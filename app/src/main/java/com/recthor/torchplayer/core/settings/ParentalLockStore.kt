package com.recthor.torchplayer.core.settings

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Optional PIN that guards loosening content restrictions: turning the +18 filter off and
 * showing hidden categories again. Only a salted hash of the PIN is stored.
 */
class ParentalLockStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("parental_lock", Context.MODE_PRIVATE)
    private val mutableHasPin = MutableStateFlow(preferences.getString(KEY_HASH, null) != null)

    val hasPin: StateFlow<Boolean> = mutableHasPin.asStateFlow()

    fun setPin(pin: String) {
        require(isValidPin(pin))
        val salt = ByteArray(16).also(SecureRandom()::nextBytes).toHex()
        preferences.edit()
            .putString(KEY_SALT, salt)
            .putString(KEY_HASH, hash(salt, pin))
            .apply()
        mutableHasPin.value = true
    }

    fun verify(pin: String): Boolean {
        val salt = preferences.getString(KEY_SALT, null) ?: return true
        val expected = preferences.getString(KEY_HASH, null) ?: return true
        return MessageDigest.isEqual(expected.toByteArray(), hash(salt, pin).toByteArray())
    }

    /** Removes the lock; callers verify the current PIN first. */
    fun clearPin() {
        preferences.edit().remove(KEY_SALT).remove(KEY_HASH).apply()
        mutableHasPin.value = false
    }

    companion object {
        const val PIN_LENGTH = 4
        private const val KEY_SALT = "salt"
        private const val KEY_HASH = "hash"

        fun isValidPin(pin: String) = pin.length == PIN_LENGTH && pin.all(Char::isDigit)

        private fun hash(salt: String, pin: String): String =
            MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).toHex()

        private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    }
}
