package org.cryptomator.presentation.viewmodel

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.util.concurrent.Executor

class OperationRunnerTest {

	private val queue = mutableListOf<Runnable>()
	private val inTest = OperationRunner(Executor { queue += it }, Dispatchers.Unconfined)

	@Test
	fun `a run cancelled in the queue never starts`() = runTest {
		var started = false
		val caller = launch(start = CoroutineStart.UNDISPATCHED) { inTest.runUseCase { started = true } }

		caller.cancel()
		queue.single().run()

		assertFalse(started)
	}
}
