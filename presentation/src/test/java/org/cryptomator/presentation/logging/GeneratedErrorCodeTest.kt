package org.cryptomator.presentation.logging

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout

class GeneratedErrorCodeTest {

	@Test
	// a separate thread, so an endless loop fails instead of hanging the run
	@Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
	fun aCircularCauseChainGetsACode() {
		val first = IllegalStateException()
		val second = IllegalArgumentException(first)
		first.initCause(second)

		assertTrue(GeneratedErrorCode.of(first).matches(Regex("[0-9A-V]{4}:[0-9A-V]{4}")))
	}
}
