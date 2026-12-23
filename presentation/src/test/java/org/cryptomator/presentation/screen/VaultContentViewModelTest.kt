package org.cryptomator.presentation.screen

import kotlinx.coroutines.Dispatchers
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.util.VaultLockWatcher
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

class VaultContentViewModelTest {

	private data class State(override val closedByLock: Boolean = false) : VaultContentState

	private class Screen(file: CloudFileModel, watcher: VaultLockWatcher) :
		VaultContentViewModel<State>(State(), OperationRunner({ it.run() }, Dispatchers.Unconfined), watcher) {

		var discarded = false

		init {
			closeWhenLocked(file)
		}

		override fun discardContent() {
			discarded = true
		}

		override fun closedByLock(state: State) = State(closedByLock = true)
	}

	@Test
	fun `a lock announced while the screen is open discards its content and closes it`() {
		val file = mock<CloudFileModel>()
		val watcher = mock<VaultLockWatcher>()
		val announceLock = argumentCaptor<() -> Unit>()

		val inTest = Screen(file, watcher)
		verify(watcher).start(eq(file), announceLock.capture())
		assertFalse(inTest.state.value.closedByLock)

		announceLock.firstValue()

		assertTrue(inTest.discarded)
		assertTrue(inTest.state.value.closedByLock)
	}
}
