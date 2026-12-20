package org.cryptomator.presentation.presenter

import android.app.Activity
import org.cryptomator.presentation.logging.Logfiles
import org.cryptomator.presentation.ui.activity.view.SettingsView
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import java.io.File
import java.util.zip.ZipFile

class SettingsPresenterTest {

	@TempDir
	lateinit var cache: File

	private val inTest = SettingsPresenter(mock(), mock())

	@BeforeEach
	fun setUp() {
		val activity = mock<Activity> { on { cacheDir } doReturn cache }
		inTest.view = mock<SettingsView> {
			on { activity() } doReturn activity
			on { context() } doReturn activity
		}
	}

	@Test
	fun withoutLogFilesNothingIsCreated() {
		assertNull(inTest.createErrorReportArchive())
		assertFalse(File(cache, "logs").exists())
	}

	@Test
	fun withLogFilesTheArchiveIsCreated() {
		File(cache, "logs").mkdirs()
		Logfiles.logfiles(File(cache, "logs")).first().writeText("a line\n")

		val archive = inTest.createErrorReportArchive()

		val entries = ZipFile(archive!!).use { zip -> zip.entries().toList().map { it.name } }
		assertEquals(listOf("0.txt"), entries)
	}
}
