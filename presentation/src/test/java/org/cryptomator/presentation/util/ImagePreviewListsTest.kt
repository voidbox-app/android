package org.cryptomator.presentation.util

import org.cryptomator.data.cloud.crypto.CryptoCloud
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.Vault
import org.cryptomator.domain.exception.MissingCryptorException
import org.cryptomator.domain.repository.VaultRepository
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.ImagePreviewFilesStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class ImagePreviewListsTest {

	private val vaultA = vault(1L)
	private val vaultB = vault(2L)

	// what the vault repository answers: a vault in this set has no key any more
	private val lockedVaults = mutableSetOf<Vault>()
	private val vaultRepository = mock<VaultRepository> {
		on { assertUnlocked(any()) } doAnswer {
			if (it.getArgument<Vault>(0) in lockedVaults) {
				throw MissingCryptorException()
			}
		}
	}

	private val inTest = ImagePreviewLists(vaultRepository)

	@Test
	fun `each viewer finds its own list, and a finished viewer's list goes without touching another's`() {
		val first = listIn(vaultA)
		val second = listIn(vaultA)
		val firstKey = inTest.put(first)
		val secondKey = inTest.put(second)

		assertNotEquals(firstKey, secondKey)
		assertEquals(first, inTest.get(firstKey))
		assertEquals(second, inTest.get(secondKey))

		inTest.remove(firstKey)

		assertNull(inTest.get(firstKey))
		assertEquals(second, inTest.get(secondKey))
	}

	@Test
	fun `locking a vault drops its lists and keeps those of a vault still unlocked`() {
		val keyA = inTest.put(listIn(vaultA))
		val keyB = inTest.put(listIn(vaultB))

		lockedVaults += vaultA
		inTest.evictLockedVaults()

		assertNull(inTest.get(keyA))
		assertEquals(vaultB, vaultOf(inTest.get(keyB)))
	}

	private fun vaultOf(list: ImagePreviewFilesStore?): Vault? = (list?.cloudFileModels?.get(list.index)?.toCloudNode()?.cloud as? CryptoCloud)?.vault

	private fun listIn(vault: Vault): ImagePreviewFilesStore = ImagePreviewFilesStore(listOf(fileIn(vault), fileIn(vault)), 1)

	private fun vault(id: Long): Vault = Vault.aVault() //
		.withId(id) //
		.withPosition(id.toInt()) //
		.withName("vault$id") //
		.withPath("/vault$id") //
		.withCloudType(CloudType.LOCAL) //
		.build()

	private fun fileIn(vault: Vault): CloudFileModel {
		val cloud = mock<CryptoCloud> { on { this.vault } doReturn vault }
		return CloudFileModel(mock<CloudFile> { on { this.cloud } doReturn cloud }, FileIcon.IMAGE)
	}
}
