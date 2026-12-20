package org.cryptomator.presentation.ui.layout

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConfirmBeforeDangerTest {

	private val stored = mutableListOf<Boolean>()
	private var warnings = 0

	private fun ConfirmBeforeDanger.tap(newValue: Boolean) = request(newValue, { warnings++ }, { stored.add(it) })

	@Test
	fun turningAProtectionOffStoresNothingUntilConfirmed() {
		val protection = ConfirmBeforeDanger(dangerousValue = false)

		protection.tap(false)

		assertEquals(1, warnings)
		assertTrue(stored.isEmpty())

		protection.confirm { stored.add(it) }

		assertEquals(listOf(false), stored)
	}

	@Test
	fun turningAProtectionBackOnIsStoredAtOnce() {
		ConfirmBeforeDanger(dangerousValue = false).tap(true)

		assertEquals(0, warnings)
		assertEquals(listOf(true), stored)
	}

	@Test
	fun turningDebugModeOnStoresNothingUntilConfirmed() {
		val debugMode = ConfirmBeforeDanger(dangerousValue = true)

		debugMode.tap(true)

		assertEquals(1, warnings)
		assertTrue(stored.isEmpty())

		debugMode.confirm { stored.add(it) }

		assertEquals(listOf(true), stored)
	}

	@Test
	fun turningDebugModeOffIsStoredAtOnce() {
		ConfirmBeforeDanger(dangerousValue = true).tap(false)

		assertEquals(0, warnings)
		assertEquals(listOf(false), stored)
	}
}
