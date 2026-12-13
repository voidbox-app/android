package org.cryptomator.presentation.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import org.cryptomator.data.cloud.crypto.CryptoCloud
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.Vault
import org.cryptomator.domain.exception.MissingCryptorException
import org.cryptomator.domain.repository.VaultRepository
import org.cryptomator.presentation.CryptomatorApp
import org.cryptomator.presentation.model.CloudFileModel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class VaultLockWatcherTest {

	private val shownVault = vault(1L)
	private val otherVault = vault(2L)

	// what the vault repository answers: a vault in this set has no key any more
	private val lockedVaults = mutableSetOf<Vault>()
	private val vaultRepository = mock<VaultRepository> {
		on { assertUnlocked(any()) } doAnswer {
			if (it.getArgument<Vault>(0) in lockedVaults) {
				throw MissingCryptorException()
			}
		}
	}
	private val app = mock<CryptomatorApp>()

	private val inTest = VaultLockWatcher(app, vaultRepository)

	@Test
	fun `the vault of the shown file still unlocked keeps the screen open`() {
		assertFalse(inTest.isVaultLocked(fileIn(shownVault)))
	}

	@Test
	fun `the vault of the shown file locked closes the screen while another vault stays unlocked`() {
		lockedVaults += shownVault

		assertTrue(inTest.isVaultLocked(fileIn(shownVault)))
	}

	@Test
	fun `another vault locked keeps the screen open`() {
		lockedVaults += otherVault

		assertFalse(inTest.isVaultLocked(fileIn(shownVault)))
	}

	@Test
	fun `a file outside a vault closes the screen only when every vault is locked`() {
		val file = fileOn(mock<Cloud>())

		whenever(app.allVaultsLocked()).thenReturn(false)
		assertFalse(inTest.isVaultLocked(file))

		whenever(app.allVaultsLocked()).thenReturn(true)
		assertTrue(inTest.isVaultLocked(file))
	}

	@Test
	fun `the screen is told once, and only when its own vault is locked`() {
		val broadcasts = mock<LocalBroadcastManager>()
		Mockito.mockStatic(LocalBroadcastManager::class.java).use { static ->
			static.`when`<LocalBroadcastManager> { LocalBroadcastManager.getInstance(any()) }.thenReturn(broadcasts)
			Mockito.mockConstruction(IntentFilter::class.java).use {
				var locks = 0
				inTest.start(fileIn(shownVault)) { locks++ }
				val receiver = argumentCaptor<BroadcastReceiver>().apply { verify(broadcasts).registerReceiver(capture(), any()) }.firstValue
				val context = mock<Context>()

				// a vault unlocked, then another vault locked
				receiver.onReceive(context, mock())
				lockedVaults += otherVault
				receiver.onReceive(context, mock())
				assertEquals(0, locks)

				lockedVaults += shownVault
				receiver.onReceive(context, mock())
				assertEquals(1, locks)
				verify(broadcasts).unregisterReceiver(receiver)

				// an announcement that was already on its way
				receiver.onReceive(context, mock())
				assertEquals(1, locks)
			}
		}
	}

	private fun vault(id: Long): Vault = Vault.aVault() //
		.withId(id) //
		.withPosition(id.toInt()) //
		.withName("vault$id") //
		.withPath("/vault$id") //
		.withCloudType(CloudType.LOCAL) //
		.build()

	private fun fileIn(vault: Vault): CloudFileModel = fileOn(mock<CryptoCloud> { on { this.vault } doReturn vault })

	private fun fileOn(cloud: Cloud): CloudFileModel = CloudFileModel(mock<CloudFile> { on { this.cloud } doReturn cloud }, FileIcon.IMAGE)
}
