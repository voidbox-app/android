package org.cryptomator.presentation.viewmodel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.io.IOException

class ScreenViewModelTest {

	private class Screen : ScreenViewModel<Unit>(Unit, OperationRunner({ it.run() }, Dispatchers.Unconfined)) {

		suspend fun failAfterCancellation() = attempt {
			currentCoroutineContext().cancel()
			throw IOException()
		}
	}

	@Test
	fun `a failure that arrives after a cancellation is not a result`() = runTest {
		var reported = false

		launch {
			Screen().failAfterCancellation()
			reported = true
		}.join()

		assertFalse(reported)
	}
}
