package org.cryptomator.presentation.ui.imagepreview

import android.os.Handler
import android.os.Looper
import java.util.ArrayDeque
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Runs image decodes one after another on one background thread, so that the pages the pager creates next to the
 * visible one never decode at the same moment. A cancelled task that has not started is dropped; a result that
 * arrives after cancelling is handed to its release function instead of the page. A failing task delivers null:
 * nothing it throws leaves the queue, so no exception text reaches a log or the crash handler.
 */
internal class SerialDecodeQueue(private val executor: Executor, private val mainThread: (Runnable) -> Unit) {

	private val lock = Any()
	private val pending = ArrayDeque<Task<*>>()
	private var draining = false

	/**
	 * Queues [work] (on the background thread; it should check the function it gets and stop early once it returns
	 * true) and calls [onResult] with its result on the main thread. [first] puts the task in front of the others.
	 */
	fun <T : Any> submit(first: Boolean, work: (isCancelled: () -> Boolean) -> T?, release: (T) -> Unit, onResult: (T?) -> Unit): Task<T> {
		val task = Task(this, work, release, onResult)
		synchronized(lock) {
			if (first) {
				pending.addFirst(task)
			} else {
				pending.addLast(task)
			}
			if (!draining) {
				draining = true
				executor.execute { drain() }
			}
		}
		return task
	}

	private fun drain() {
		while (true) {
			val task = synchronized(lock) {
				pending.pollFirst() ?: run {
					draining = false
					return
				}
			}
			try {
				task.run()
			} catch (e: Throwable) {
				// the queue has to keep going for the next page; the reason is not kept anywhere
			}
		}
	}

	class Task<T : Any> internal constructor(
		private val queue: SerialDecodeQueue,
		private val work: (isCancelled: () -> Boolean) -> T?,
		private val release: (T) -> Unit,
		private var onResult: ((T?) -> Unit)?,
	) {

		@Volatile
		private var cancelled = false

		/** Main thread only. */
		fun cancel() {
			cancelled = true
			onResult = null
			synchronized(queue.lock) {
				queue.pending.remove(this)
			}
		}

		/** Moves a task that has not started yet in front of the others. */
		fun moveToFront() {
			synchronized(queue.lock) {
				if (queue.pending.remove(this)) {
					queue.pending.addFirst(this)
				}
			}
		}

		internal fun run() {
			if (cancelled) {
				return
			}
			val result = try {
				work { cancelled }
			} catch (e: Throwable) {
				null
			}
			queue.mainThread(Runnable { deliver(result) })
		}

		private fun deliver(result: T?) {
			val callback = onResult
			if (cancelled || callback == null) {
				result?.let(release)
				return
			}
			onResult = null
			callback(result)
		}
	}

	companion object {

		val shared: SerialDecodeQueue by lazy {
			val executor = ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, LinkedBlockingQueue()) { runnable -> Thread(runnable, "image-preview-decode") }
			executor.allowCoreThreadTimeOut(true)
			val mainHandler = Handler(Looper.getMainLooper())
			SerialDecodeQueue(executor) { mainHandler.post(it) }
		}
	}
}
