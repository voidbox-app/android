package org.cryptomator.presentation.screen

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.cryptomator.domain.executor.ThreadExecutor
import org.cryptomator.domain.usecases.CancelSignal
import java.util.concurrent.Executor
import javax.inject.Inject

/**
 * Runs screen operations off the main thread. Used through [ScreenViewModel].
 *
 * [runUseCase] queues use cases on the shared worker pool with a [CancelSignal].
 * [runFileWork] runs local file operations outside that pool.
 */
class OperationRunner(private val pool: Executor, private val io: CoroutineDispatcher) {

	@Inject
	constructor(pool: ThreadExecutor) : this(pool, Dispatchers.IO)

	suspend fun <T> runUseCase(block: (CancelSignal) -> T): T = suspendCancellableCoroutine { continuation ->
		val cancelled = Job()
		continuation.invokeOnCancellation { cancelled.cancel() }
		pool.execute {
			if (continuation.isActive) {
				continuation.resumeWith(runCatching { block(JobCancelSignal(cancelled)) })
			}
		}
	}

	suspend fun <T> runFileWork(block: () -> T): T = withContext(io) { block() }
}

private class JobCancelSignal(private val job: Job) : CancelSignal {

	override fun isCancelled(): Boolean = job.isCancelled

	override fun onCancel(action: Runnable) {
		job.invokeOnCompletion { action.run() }
	}
}
