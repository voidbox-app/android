package org.cryptomator.presentation.screen

import org.cryptomator.domain.CloudType
import org.cryptomator.domain.Vault
import org.cryptomator.domain.exception.MissingCryptorException
import org.cryptomator.domain.repository.VaultRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class ScreenArgumentsTest {

	private val vaultA = vault(1L)
	private val vaultB = vault(2L)
	private val vaultRepository = mock<VaultRepository>()
	private val inTest = ScreenArguments(vaultRepository)

	@Test
	fun `each screen finds its own data, and a finished screen's data goes without touching another's`() {
		val firstKey = inTest.put("first", vaultA)
		val secondKey = inTest.put("second", vaultA)

		inTest.remove(firstKey)

		assertNull(inTest.get(firstKey))
		assertEquals("second", inTest.get(secondKey))
	}

	@Test
	fun `locking a vault drops its data only, and data without a vault stays also when no vault is open`() {
		val keyA = inTest.put("in A", vaultA)
		val keyB = inTest.put("in B", vaultB)
		val keyOfNone = inTest.put("in none", null)
		whenever(vaultRepository.assertUnlocked(vaultA)).doThrow(MissingCryptorException())

		inTest.evictLockedVaults()

		assertEquals(listOf(null, "in B", "in none"), listOf(keyA, keyB, keyOfNone).map(inTest::get))

		whenever(vaultRepository.assertUnlocked(vaultB)).doThrow(MissingCryptorException())
		inTest.evictLockedVaults()

		assertEquals(listOf(null, null, "in none"), listOf(keyA, keyB, keyOfNone).map(inTest::get))
	}

	private fun vault(id: Long): Vault = Vault.aVault() //
		.withId(id) //
		.withPosition(id.toInt()) //
		.withName("vault$id") //
		.withPath("/vault$id") //
		.withCloudType(CloudType.LOCAL) //
		.build()
}
