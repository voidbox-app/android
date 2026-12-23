package org.cryptomator.presentation.screen

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.cryptomator.domain.usecases.CancelSignal

/**
 * Base class for screen ViewModels.
 *
 * The screen observes [state], which subclasses modify through [update].
 * Operations run through [runUseCase] or [runFileWork], both within [attempt].
 */
abstract class ScreenViewModel<S : Any>(initial: S, private val operations: OperationRunner) : ViewModel() {

	private val mutableState = MutableStateFlow(initial)
	val state: StateFlow<S> = mutableState.asStateFlow()

	protected val current: S
		get() = mutableState.value

	protected fun update(change: (S) -> S) = mutableState.update(change)

	/**
	 * On cancellation the caller goes on at once: a run still queued never starts, a started one is told through its
	 * [CancelSignal] and its result is dropped.
	 */
	protected suspend fun <T> runUseCase(block: (CancelSignal) -> T): T = operations.runUseCase(block)

	/** For work on local files, which must not queue behind transfers. */
	protected suspend fun <T> runFileWork(block: () -> T): T = operations.runFileWork(block)

	/**
	 * Returns the outcome of [block] as a [Result], propagating cancellation.
	 */
	protected suspend fun <T> attempt(block: suspend () -> T): Result<T> {
		return try {
			Result.success(block())
		} catch (e: Exception) {
			// a failure can still arrive after a cancellation, such as a lock; it must not become a result
			currentCoroutineContext().ensureActive()
			Result.failure(e)
		}
	}
}
