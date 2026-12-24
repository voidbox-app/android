package org.cryptomator.presentation.screen

import org.cryptomator.domain.Vault
import org.cryptomator.domain.repository.VaultRepository
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps in memory the data a screen is started with when it must not be in the Intent, which Android stores outside the app.
 *
 * Whoever starts the screen calls [put], naming the vault the data belongs to, if any, and passes only the key in the Intent.
 * The ViewModel of the started screen reads the data with [get], closes the screen if there is none, as after process death,
 * and calls [remove] when the screen finishes. Data of a vault also goes when that vault is locked. Data without a vault goes
 * only with [remove], so its owner has to call it on every way out of the screen.
 *
 * TODO: by the Android architecture guide such app-wide storage is closer to the data layer. It may move there when epic #164
 * makes the data layer the source of truth for state.
 */
@Singleton
class ScreenArguments @Inject constructor(private val vaultRepository: VaultRepository) {

	private class Entry(val data: Any, val vault: Vault?)

	private val entries = ConcurrentHashMap<String, Entry>()

	fun put(data: Any, vault: Vault?): String {
		val key = UUID.randomUUID().toString()
		entries[key] = Entry(data, vault)
		return key
	}

	fun get(key: String): Any? = entries[key]?.data

	fun remove(key: String) {
		entries.remove(key)
	}

	fun evictLockedVaults() {
		entries.values.removeIf { it.vault != null && isLocked(it.vault) }
	}

	private fun isLocked(vault: Vault): Boolean = try {
		vaultRepository.assertUnlocked(vault)
		false
	} catch (e: Exception) {
		true
	}
}
