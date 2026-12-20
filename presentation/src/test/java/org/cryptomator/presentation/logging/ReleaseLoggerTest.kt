package org.cryptomator.presentation.logging

import android.content.Context
import android.content.SharedPreferences
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import java.io.File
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
	fun debugModeFollowsTheStoredPreference() {
		var stored = true
		val preferences = mock<SharedPreferences> { on { getBoolean(eq("debugMode"), any()) } doAnswer { stored } }
		val context = mock<Context> {
			on { cacheDir } doReturn cache
			on { getSharedPreferences(any(), any()) } doReturn preferences
		}
		val logger = ReleaseLogger(context)
		val listener = argumentCaptor<SharedPreferences.OnSharedPreferenceChangeListener>()
		verify(preferences).registerOnSharedPreferenceChangeListener(listener.capture())

		logger.i("first line")
		assertTrue(logText().contains("first line"))

		stored = false
		listener.firstValue.onSharedPreferenceChanged(preferences, "debugMode")
		logger.i("while off")
		assertFalse(logsDir.exists())

		stored = true
		listener.firstValue.onSharedPreferenceChanged(preferences, "debugMode")
		logger.i("on again")
		assertTrue(logText().contains("on again"))
		assertFalse(logText().contains("while off"))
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
