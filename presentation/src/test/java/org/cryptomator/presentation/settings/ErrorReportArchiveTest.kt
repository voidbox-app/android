package org.cryptomator.presentation.settings

import android.content.Context
import org.cryptomator.presentation.logging.Logfiles
import org.cryptomator.util.SharedPreferencesHandler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

class ErrorReportArchiveTest {

	@TempDir
	lateinit var cache: File

	private val preferences = mock<SharedPreferencesHandler> { on { debugMode() } doReturn true }
	private val inTest = ErrorReportArchive(mock<Context> { on { cacheDir } doAnswer { cache } }, preferences)

	@Test
	fun `without log files nothing is created`() {
		assertNull(inTest.create())
		assertFalse(File(cache, "logs").exists())
	}

	@Test
	fun `debug mode turned off while the log is packed leaves no archive`() {
		writeLogfile()
		whenever(preferences.debugMode()).thenReturn(false)

		assertThrows(IOException::class.java) { inTest.create() }

		assertFalse(File(cache, "logs/logs.zip").exists())
	}

	@Test
	fun `the log files are packed with their content`() {
		writeLogfile()

		val contents = ZipFile(inTest.create()!!).use { zip ->
			zip.entries().toList().associate { it.name to zip.getInputStream(it).reader().readText() }
		}

		assertEquals(mapOf("0.txt" to "a line\n"), contents)
	}

	private fun writeLogfile() {
		File(cache, "logs").mkdirs()
		Logfiles.logfiles(File(cache, "logs")).first().writeText("a line\n")
	}
}
