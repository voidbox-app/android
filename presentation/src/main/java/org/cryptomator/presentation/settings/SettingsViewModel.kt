package org.cryptomator.presentation.settings

import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.launch
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.PermissionNotGrantedException
import org.cryptomator.presentation.screen.OperationRunner
import org.cryptomator.presentation.screen.ScreenViewModel
import org.cryptomator.util.SharedPreferencesHandler
import java.io.File
import timber.log.Timber

data class SettingsState(
	val askingBatteryOptimizations: Boolean = false,
	val askingMicrosoftWorkaround: Boolean = false,
	val dangerWarning: DangerWarning? = null,
	val confirmedDanger: DangerWarning? = null,
	val requestingPhotoPermissions: Boolean = false,
	val photoPermissionsRefused: Boolean = false,
	val preparingErrorReport: Boolean = false,
	val errorReport: ErrorReport? = null,
	@StringRes val errorMessage: Int? = null,
	val error: Throwable? = null,
	val cacheSize: Long? = null,
	val clearingCache: Boolean = false,
)

data class ErrorReport(val archive: File?)

class SettingsViewModel @AssistedInject constructor(
	private val preferences: SharedPreferencesHandler,
	private val autoUploadJob: AutoUploadJob,
	private val errorReportArchive: ErrorReportArchive,
	private val fileCache: FileCache,
	operations: OperationRunner,
) : ScreenViewModel<SettingsState>(SettingsState(), operations) {

	@AssistedFactory
	interface Factory {

		fun create(): SettingsViewModel
	}

	private var awaitingPhotoPermissions = false

	init {
		if (preferences.usePhotoUpload()) {
			askBatteryOptimizationsIfNeeded()
		}
		countCache()
	}

	private fun askBatteryOptimizationsIfNeeded() {
		if (autoUploadJob.isBatteryUseOptimized() && !preferences.askBatteryOptimizationsDialogDisabled()) {
			update { it.copy(askingBatteryOptimizations = true) }
		}
	}

	fun batteryOptimizationsAnswered(askAgain: Boolean) {
		if (!askAgain) {
			preferences.setAskBatteryOptimizationsDialogDisabled(true)
		}
		update { it.copy(askingBatteryOptimizations = false) }
	}

	fun requestPhotoPermissions() {
		if (!awaitingPhotoPermissions) {
			update { it.copy(requestingPhotoPermissions = true) }
		}
	}

	fun photoPermissionsRequested() {
		awaitingPhotoPermissions = true
		update { it.copy(requestingPhotoPermissions = false) }
	}

	fun onPhotoPermissionsAnswered(granted: Boolean) {
		awaitingPhotoPermissions = false
		if (!preferences.usePhotoUpload()) {
			return
		}
		if (granted) {
			autoUploadJob.schedule()
			askBatteryOptimizationsIfNeeded()
		} else {
			update {
				it.copy(
					askingBatteryOptimizations = false,
					photoPermissionsRefused = true,
					error = PermissionNotGrantedException(R.string.permission_snackbar_auth_auto_upload)
				)
			}
		}
	}

	fun photoUploadTurnedOff() {
		autoUploadJob.cancel()
		update { it.copy(photoPermissionsRefused = false) }
	}

	private fun countCache() {
		viewModelScope.launch {
			attempt {
				runFileWork { fileCache.size() }
			}.onSuccess { size ->
				// a clearing can finish first, its count is the newer one
				update { it.copy(cacheSize = it.cacheSize ?: size) }
			}.onFailure { error ->
				Timber.e(error, "Counting the cache failed")
			}
		}
	}

	fun clearCache() {
		if (current.clearingCache) {
			return
		}
		update { it.copy(clearingCache = true) }
		viewModelScope.launch {
			attempt {
				runFileWork {
					fileCache.clear()
					fileCache.size()
				}
			}.onSuccess { size ->
				update { it.copy(clearingCache = false, cacheSize = size) }
			}.onFailure { error ->
				Timber.e(error, "Clearing the cache failed")
				update { it.copy(clearingCache = false) }
			}
		}
	}

	fun askMicrosoftWorkaround() = update { it.copy(askingMicrosoftWorkaround = true) }

	fun acceptMicrosoftWorkaround() {
		preferences.turnOnMicrosoftWorkaround()
		update { it.copy(askingMicrosoftWorkaround = false) }
	}

	fun rejectMicrosoftWorkaround() = update { it.copy(askingMicrosoftWorkaround = false) }

	fun warnBeforeDanger(warning: DangerWarning) = update { it.copy(dangerWarning = warning) }

	fun confirmDanger(warning: DangerWarning) = update { if (it.dangerWarning == warning) it.copy(dangerWarning = null, confirmedDanger = warning) else it }

	fun rejectDanger(warning: DangerWarning) = update { if (it.dangerWarning == warning) it.copy(dangerWarning = null) else it }

	fun confirmedDangerApplied() = update { it.copy(confirmedDanger = null) }

	fun prepareErrorReport() {
		if (current.preparingErrorReport || current.errorReport != null) {
			return
		}
		update { it.copy(preparingErrorReport = true) }
		viewModelScope.launch {
			attempt {
				runFileWork { errorReportArchive.create() }
			}.onSuccess { archive ->
				update { it.copy(preparingErrorReport = false, errorReport = ErrorReport(archive)) }
			}.onFailure { error ->
				Timber.e(error, "Sending error report failed")
				update { it.copy(preparingErrorReport = false, errorMessage = R.string.screen_settings_error_report_failed) }
			}
		}
	}

	fun errorReportShared() = update { it.copy(errorReport = null) }

	fun errorMessageShown() = update { it.copy(errorMessage = null) }

	fun errorShown() = update { it.copy(error = null) }
}
