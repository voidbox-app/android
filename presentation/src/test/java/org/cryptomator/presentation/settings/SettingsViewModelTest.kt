package org.cryptomator.presentation.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.PermissionNotGrantedException
import org.cryptomator.presentation.screen.OperationRunner
import org.cryptomator.util.SharedPreferencesHandler
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

	private val scheduler = TestCoroutineScheduler()
	private val preferences = mock<SharedPreferencesHandler>()
	private val autoUploadJob = mock<AutoUploadJob> { on { isBatteryUseOptimized() } doReturn true }
	private val errorReportArchive = mock<ErrorReportArchive>()
	private var cachedBytes = 5L
	private val fileCache = mock<FileCache> {
		on { size() } doAnswer { cachedBytes }
		on { clear() } doAnswer { cachedBytes = 0 }
	}
	private val inTest by lazy { SettingsViewModel(preferences, autoUploadJob, errorReportArchive, fileCache, OperationRunner({ it.run() }, StandardTestDispatcher(scheduler))) }

	private val state
		get() = inTest.state.value

	@BeforeEach
	fun setup() = Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))

	@AfterEach
	fun tearDown() = Dispatchers.resetMain()

	@Test
	fun `only the danger that was warned about can be confirmed, and once`() {
		inTest.confirmDanger(DangerWarning.SECURE_SCREEN)
		assertEquals(SettingsState(), state)

		inTest.warnBeforeDanger(DangerWarning.DEBUG_MODE)
		inTest.confirmDanger(DangerWarning.SECURE_SCREEN)
		assertEquals(SettingsState(dangerWarning = DangerWarning.DEBUG_MODE), state)

		inTest.confirmDanger(DangerWarning.DEBUG_MODE)
		assertEquals(SettingsState(confirmedDanger = DangerWarning.DEBUG_MODE), state)

		inTest.confirmedDangerApplied()
		assertEquals(SettingsState(), state)
	}

	@Test
	fun `a refused danger changes nothing, not even with a late confirmation`() {
		inTest.warnBeforeDanger(DangerWarning.SECURE_SCREEN)

		inTest.rejectDanger(DangerWarning.SECURE_SCREEN)
		inTest.confirmDanger(DangerWarning.SECURE_SCREEN)

		assertEquals(SettingsState(), state)
	}

	@Test
	fun `the battery question waits for its answer and keeps "do not ask again"`() {
		whenever(preferences.usePhotoUpload()).thenReturn(true)
		assertTrue(state.askingBatteryOptimizations)

		inTest.batteryOptimizationsAnswered(askAgain = true)
		assertFalse(state.askingBatteryOptimizations)
		verify(preferences, never()).setAskBatteryOptimizationsDialogDisabled(any())

		inTest.batteryOptimizationsAnswered(askAgain = false)
		verify(preferences).setAskBatteryOptimizationsDialogDisabled(true)
	}

	@Test
	fun `the battery question is not asked again after "do not ask again"`() {
		whenever(preferences.usePhotoUpload()).thenReturn(true)
		whenever(preferences.askBatteryOptimizationsDialogDisabled()).thenReturn(true)
		assertFalse(state.askingBatteryOptimizations)
	}

	@Test
	fun `the Microsoft workaround is turned on only when its note is accepted`() {
		inTest.askMicrosoftWorkaround()
		assertTrue(state.askingMicrosoftWorkaround)
		inTest.rejectMicrosoftWorkaround()
		assertFalse(state.askingMicrosoftWorkaround)
		verify(preferences, never()).turnOnMicrosoftWorkaround()

		inTest.askMicrosoftWorkaround()
		inTest.acceptMicrosoftWorkaround()
		assertFalse(state.askingMicrosoftWorkaround)
		verify(preferences).turnOnMicrosoftWorkaround()
	}

	@Test
	fun `granted photo permissions start the auto upload if it is on, also without a request of this ViewModel`() {
		inTest.requestPhotoPermissions()
		assertTrue(state.requestingPhotoPermissions)
		inTest.photoPermissionsRequested()
		inTest.requestPhotoPermissions()
		assertFalse(state.requestingPhotoPermissions)

		inTest.onPhotoPermissionsAnswered(true)
		verify(autoUploadJob, never()).schedule()

		whenever(preferences.usePhotoUpload()).thenReturn(true)
		inTest.onPhotoPermissionsAnswered(true)
		verify(autoUploadJob).schedule()
		assertEquals(SettingsState(askingBatteryOptimizations = true), state)
	}

	@Test
	fun `refused photo permissions turn the auto upload off, are reported once and can be requested again`() {
		inTest.requestPhotoPermissions()
		inTest.photoPermissionsRequested()
		whenever(preferences.usePhotoUpload()).thenReturn(true)

		inTest.onPhotoPermissionsAnswered(false)
		assertTrue(state.photoPermissionsRefused)
		assertTrue(state.error is PermissionNotGrantedException)

		inTest.photoUploadTurnedOff()
		inTest.errorShown()
		assertEquals(SettingsState(), state)

		inTest.requestPhotoPermissions()
		assertTrue(state.requestingPhotoPermissions)
	}

	@Test
	fun `refused photo permissions withdraw the battery question asked at the start`() {
		whenever(preferences.usePhotoUpload()).thenReturn(true)
		assertTrue(state.askingBatteryOptimizations)

		inTest.onPhotoPermissionsAnswered(false)

		assertFalse(state.askingBatteryOptimizations)
	}

	@Test
	fun `the error report is prepared and shared once`() {
		val archive = File("logs.zip")
		whenever(errorReportArchive.create()).thenReturn(archive)

		inTest.prepareErrorReport()
		inTest.prepareErrorReport()
		assertTrue(state.preparingErrorReport)
		scheduler.advanceUntilIdle()
		inTest.prepareErrorReport()
		scheduler.advanceUntilIdle()

		verify(errorReportArchive).create()
		assertEquals(SettingsState(errorReport = ErrorReport(archive), cacheSize = 5), state)

		inTest.errorReportShared()
		assertEquals(SettingsState(cacheSize = 5), state)
	}

	@Test
	fun `a failed error report shares nothing and is reported once`() {
		whenever(errorReportArchive.create()).thenAnswer { throw IOException() }

		inTest.prepareErrorReport()
		scheduler.advanceUntilIdle()
		assertEquals(SettingsState(errorMessage = R.string.screen_settings_error_report_failed, cacheSize = 5), state)

		inTest.errorMessageShown()
		assertEquals(SettingsState(cacheSize = 5), state)
	}

	@Test
	fun `turning the photo upload off cancels its job`() {
		inTest.photoUploadTurnedOff()

		verify(autoUploadJob).cancel()
	}

	@Test
	fun `the cache is counted at creation and not again for a re-created screen`() = runTest(scheduler) {
		assertNull(state.cacheSize)

		repeat(2) {
			scheduler.advanceUntilIdle()
			assertEquals(5L, inTest.state.first().cacheSize)
		}
		scheduler.advanceUntilIdle()

		verify(fileCache).size()
	}

	@Test
	fun `the cache is cleared once at a time and counted again afterwards`() {
		inTest.clearCache()
		inTest.clearCache()
		assertTrue(state.clearingCache)
		scheduler.advanceUntilIdle()

		verify(fileCache).clear()
		assertEquals(SettingsState(cacheSize = 0), state)
	}
}
