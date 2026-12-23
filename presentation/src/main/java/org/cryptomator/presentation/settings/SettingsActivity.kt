package org.cryptomator.presentation.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.cryptomator.generator.Activity
import org.cryptomator.presentation.BuildConfig
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.ActivitySettingsBinding
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.screen.renderDialog
import org.cryptomator.presentation.screen.renderWhileStarted
import org.cryptomator.presentation.screen.viewModelComponent
import org.cryptomator.presentation.ui.activity.BaseActivity
import org.cryptomator.presentation.ui.dialog.GenericProgressDialog
import java.io.File
import kotlin.system.exitProcess

@Activity
class SettingsActivity : BaseActivity<ActivitySettingsBinding>(ActivitySettingsBinding::inflate) {

	private val viewModel: SettingsViewModel by viewModels {
		viewModelFactory { initializer { viewModelComponent().settingsViewModelFactory().create() } }
	}

	private val photoPermissions = registerForActivityResult(RequestMultiplePermissions()) { answers ->
		viewModel.onPhotoPermissionsAnswered(answers.isNotEmpty() && answers.values.all { it })
	}

	override fun setupView() {
		setupToolbar()
		setupDialogAnswers()
		renderWhileStarted(viewModel.state, ::render)
	}

	private fun setupToolbar() {
		binding.mtToolbar.toolbar.setTitle(R.string.screen_settings_title)
		setSupportActionBar(binding.mtToolbar.toolbar)
	}

	private fun setupDialogAnswers() {
		supportFragmentManager.setFragmentResultListener(AskIgnoreBatteryOptimizationsDialog.ANSWER, this) { _, answer ->
			viewModel.batteryOptimizationsAnswered(answer.getBoolean(AskIgnoreBatteryOptimizationsDialog.ASK_AGAIN))
			if (answer.getBoolean(AskIgnoreBatteryOptimizationsDialog.OPEN_SETTINGS)) {
				startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
			}
		}
		supportFragmentManager.setFragmentResultListener(DangerWarningDialog.ANSWER, this) { _, answer ->
			val warning = DangerWarning.valueOf(checkNotNull(answer.getString(DangerWarningDialog.WARNING)))
			if (answer.getBoolean(DangerWarningDialog.CONFIRMED)) {
				viewModel.confirmDanger(warning)
			} else {
				viewModel.rejectDanger(warning)
			}
		}
		supportFragmentManager.setFragmentResultListener(MicrosoftWorkaroundDisclaimerDialog.ANSWER, this) { _, answer ->
			if (answer.getBoolean(MicrosoftWorkaroundDisclaimerDialog.ACCEPTED)) {
				viewModel.acceptMicrosoftWorkaround()
				// process gets restarted so just exit it
				exitProcess(0)
			}
			viewModel.rejectMicrosoftWorkaround()
		}
	}

	private fun render(state: SettingsState) {
		renderDialogs(state)
		if (state.requestingPhotoPermissions) {
			viewModel.photoPermissionsRequested()
			photoPermissions.launch(requiredPhotoPermissions())
		}
		if (state.photoPermissionsRefused) {
			settingsFragment().disableAutoUpload()
			viewModel.photoUploadTurnedOff()
		}
		state.confirmedDanger?.let {
			settingsFragment().confirmDanger(it)
			viewModel.confirmedDangerApplied()
		}
		state.errorReport?.let {
			viewModel.errorReportShared()
			shareErrorReport(it.archive)
		}
		state.errorMessage?.let {
			showError(it)
			viewModel.errorMessageShown()
		}
		state.error?.let {
			exceptionMappings.handle(this, it)
			viewModel.errorShown()
		}
	}

	private fun renderDialogs(state: SettingsState) {
		supportFragmentManager.renderDialog(ERROR_REPORT_PROGRESS, state.preparingErrorReport) { GenericProgressDialog.create(ProgressModel.GENERIC, locksOrientation = false) }
		supportFragmentManager.renderDialog(BATTERY_OPTIMIZATIONS, state.askingBatteryOptimizations) { AskIgnoreBatteryOptimizationsDialog() }
		supportFragmentManager.renderDialog(MICROSOFT_WORKAROUND, state.askingMicrosoftWorkaround) { MicrosoftWorkaroundDisclaimerDialog() }
		DangerWarning.entries.forEach { warning ->
			supportFragmentManager.renderDialog(warning.name, state.dangerWarning == warning) { DangerWarningDialog.newInstance(warning) }
		}
	}

	private fun requiredPhotoPermissions(): Array<String> = if (Build.VERSION.SDK_INT > Build.VERSION_CODES.S_V2) {
		arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
	} else {
		arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
	}

	private fun shareErrorReport(archive: File?) {
		// no fixed recipient: the share sheet lets the user pick where the archive goes
		val email = EmailBuilder.anEmail() //
			.withSubject(getString(R.string.error_report_subject)) //
			.withBody(errorReportEmailBody())
		archive?.let { email.attach(it) }
		email.send(this)
	}

	private fun errorReportEmailBody(): String {
		return StringBuilder().append("## ").append(getString(R.string.error_report_subject)).append("\n\n") //
			.append("### ").append(getString(R.string.error_report_section_summary)).append('\n') //
			.append(getString(R.string.error_report_summary_description)).append("\n\n") //
			.append("### ").append(getString(R.string.error_report_section_device)).append("\n") //
			.append("Voidbox v").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\n") //
			.append("Android ").append(Build.VERSION.RELEASE).append(" / API").append(Build.VERSION.SDK_INT).append("\n") //
			.append("Device ").append(Build.MODEL) //
			.toString()
	}

	private fun settingsFragment(): SettingsFragment = supportFragmentManager.findFragmentByTag("SettingsFragment") as SettingsFragment

	override fun snackbarView(): View = binding.root

	companion object {

		private const val ERROR_REPORT_PROGRESS = "errorReportProgress"
		private const val BATTERY_OPTIMIZATIONS = "batteryOptimizations"
		private const val MICROSOFT_WORKAROUND = "microsoftWorkaround"
	}
}
