package org.cryptomator.presentation.logging

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class ReleaseLoggerTest {

	@TempDir
	lateinit var cache: File

	private val logsDir: File by lazy { File(cache, "logs") }

	@Test
	fun nothingIsWrittenWithDebugModeOff() {
		val logger = ReleaseLogger(logsDir, false)

		logger.e(IllegalStateException("x"), "an error")
		logger.w("a warning")
		logger.i("an info")

		assertFalse(logsDir.exists())
	}

	@Test
	fun startWithDebugModeOffDeletesLogsAndArchive() {
		writeLogsAndArchive()

		ReleaseLogger(logsDir, false)

		assertFalse(logsDir.exists())
	}

	@Test
	fun startWithDebugModeOnKeepsLogsAndWrites() {
		writeLogsAndArchive()

		ReleaseLogger(logsDir, true).i("written")

		assertTrue(File(logsDir, "logs.zip").exists())
		assertTrue(logText().contains("written"))
	}

	@Test
	fun turningDebugModeOffDeletesLogsAndArchive() {
		val logger = ReleaseLogger(logsDir, true)
		logger.i("before")
		File(logsDir, "logs.zip").writeText("archive")

		logger.setDebugMode(false)
		logger.e("after")

		assertFalse(logsDir.exists())
	}

	@Test
	fun turningDebugModeOnAgainWritesWithoutRestart() {
		val logger = ReleaseLogger(logsDir, true)
		logger.i("before")
		logger.setDebugMode(false)

		logger.setDebugMode(true)
		logger.i("again")

		assertTrue(logText().contains("again"))
		assertFalse(logText().contains("before"))
	}

	@Test
	fun threadsStillLoggingWriteNothingAfterDebugModeIsTurnedOff() {
		val logger = ReleaseLogger(logsDir, true)
		val started = CountDownLatch(THREADS)
		val stop = AtomicBoolean(false)
		val threads = (1..THREADS).map {
			thread {
				started.countDown()
				while (!stop.get()) {
					logger.i("busy")
				}
			}
		}
		started.await()
		Thread.sleep(50)

		logger.setDebugMode(false)
		Thread.sleep(50)
		stop.set(true)
		threads.forEach { it.join() }

		assertFalse(logsDir.exists())
	}

	@Test
	fun exceptionMessagesNeverReachTheFile() {
		val logger = ReleaseLogger(logsDir, true)
		val cause = FileNotFoundException("/cache/decrypted/Holiday in Paris.jpg: open failed")
		val exception = IllegalStateException("Holiday in Paris.jpg", cause)

		logger.e(exception, "Could not open %s", "a .jpg file")
		logger.e(exception)

		val text = logText()
		assertFalse(text.contains("Holiday"))
		assertTrue(text.contains("Could not open a .jpg file"))
		assertTrue(text.contains("java.lang.IllegalStateException\n\tat "))
		assertTrue(text.contains("Caused by: java.io.FileNotFoundException\n\tat "))
		assertTrue(text.contains("ErrorCode: "))
	}

	@Test
	fun aTraceThatCannotBeCutOffDropsTheWholeText() {
		val logger = ReleaseLogger(logsDir, true)

		logger.e(ChangingTextException(), "caller text")

		val text = logText()
		assertFalse(text.contains("Holiday"))
		assertFalse(text.contains("caller text"))
		assertTrue(text.contains(ChangingTextException::class.java.name + "\n\tat "))
	}

	// prints a different text each time, so the trace Timber appended never matches the one printed again
	private class ChangingTextException : RuntimeException() {

		private var calls = 0

		override fun toString(): String = "Holiday in Paris ${calls++}.jpg"
	}

	private fun writeLogsAndArchive() {
		logsDir.mkdirs()
		Logfiles.logfiles(logsDir).forEach { it.writeText("old line\n") }
		File(logsDir, "logs.zip").writeText("archive")
	}

	private fun logText(): String = Logfiles.logfiles(logsDir).filter { it.exists() }.joinToString("\n") { it.readText() }

	companion object {

		private const val THREADS = 4
	}
}
