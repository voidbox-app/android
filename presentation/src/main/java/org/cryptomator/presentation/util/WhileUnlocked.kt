package org.cryptomator.presentation.util

/**
 * Puts something decrypted into memory only while its vault is unlocked. Checked before the put, so a lookup that
 * ends after the vault locked adds nothing, and again after it, so a put that races the lock is taken back. Locking
 * removes the cryptor before it evicts, so whatever the second check misses the eviction removes.
 */
object WhileUnlocked {

	/** Runs [put] when [unlocked]; runs [remove] when the vault locked meanwhile. True when the put stands. */
	fun put(unlocked: () -> Boolean, put: () -> Unit, remove: () -> Unit): Boolean {
		if (!unlocked()) {
			return false
		}
		put()
		if (unlocked()) {
			return true
		}
		remove()
		return false
	}
}
