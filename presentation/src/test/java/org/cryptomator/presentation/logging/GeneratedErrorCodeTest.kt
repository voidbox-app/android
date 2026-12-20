package org.cryptomator.presentation.logging

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout

class GeneratedErrorCodeTest {

	@Test
	@Timeout(5)
	fun aCircularCauseChainGetsACode() {
		val first = IllegalStateException()
		val second = IllegalArgumentException(first)
		first.initCause(second)

		assertTrue(GeneratedErrorCode.of(first).matches(Regex("[0-9A-V]{4}:[0-9A-V]{4}")))
	}
}
