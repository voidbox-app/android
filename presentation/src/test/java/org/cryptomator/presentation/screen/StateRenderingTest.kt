package org.cryptomator.presentation.screen

import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
class StateRenderingTest {

	private data class State(override val closedByLock: Boolean) : VaultContentState

	private val stoppedScreen = mock<ComponentActivity>()
	private var closed = 0

	@BeforeEach
	fun setUp() {
		Dispatchers.setMain(UnconfinedTestDispatcher())
		val lifecycle = LifecycleRegistry.createUnsafe(stoppedScreen)
		whenever(stoppedScreen.lifecycle).thenReturn(lifecycle)
		lifecycle.currentState = Lifecycle.State.CREATED
	}

	@AfterEach
	fun tearDown() = Dispatchers.resetMain()

	@Test
	fun `a stopped screen is closed at the moment its vault locks`() {
		val state = MutableStateFlow<VaultContentState>(State(closedByLock = false))
		stoppedScreen.closeAtOnceWhenVaultLocks(state) { closed++ }
		assertEquals(0, closed)

		state.value = State(closedByLock = true)

		assertEquals(1, closed)
	}

	@Test
	fun `a stopped screen is closed at the moment its work is done`() {
		val done = MutableStateFlow(false)
		stoppedScreen.closeAtOnceWhenWorkIsDone(done, { it }) { closed++ }
		assertEquals(0, closed)

		done.value = true

		assertEquals(1, closed)
	}
}
