package org.cryptomator.presentation.ui.activity

import android.view.View
import org.cryptomator.generator.Activity
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.ActivitySettingsBinding
import org.cryptomator.presentation.presenter.SettingsPresenter
import org.cryptomator.presentation.ui.activity.view.SettingsView
import org.cryptomator.presentation.ui.dialog.AskIgnoreBatteryOptimizationsDialog
import org.cryptomator.presentation.ui.dialog.DangerWarningDialog
import org.cryptomator.presentation.ui.dialog.MicrosoftWorkaroundDisclaimerDialog
import org.cryptomator.presentation.ui.fragment.SettingsFragment
import javax.inject.Inject

@Activity
class SettingsActivity : BaseActivity<ActivitySettingsBinding>(ActivitySettingsBinding::inflate),
	SettingsView,
	AskIgnoreBatteryOptimizationsDialog.Callback,
	DangerWarningDialog.Callback,
	MicrosoftWorkaroundDisclaimerDialog.Callback {

	@Inject
	lateinit var presenter: SettingsPresenter

	override fun setupView() {
		setupToolbar()
		presenter.checkAutoUploadEnabledAndBatteryOptimizationDisabled()
	}

	private fun setupToolbar() {
		binding.mtToolbar.toolbar.setTitle(R.string.screen_settings_title)
		setSupportActionBar(binding.mtToolbar.toolbar)
	}

	fun presenter(): SettingsPresenter = presenter

	override fun onAskIgnoreBatteryOptimizationsAccepted() {
		presenter.askIgnoreBatteryOptimizationsAccepted()
	}

	override fun onAskIgnoreBatteryOptimizationsRejected(askAgain: Boolean) {
		presenter.onAskIgnoreBatteryOptimizationsRejected(askAgain);
	}

	override fun onDangerConfirmed(preferenceKey: String) {
		settingsFragment().confirmDanger(preferenceKey)
	}

	private fun settingsFragment(): SettingsFragment = supportFragmentManager.findFragmentByTag("SettingsFragment") as SettingsFragment

	fun grantLocalStoragePermissionForAutoUpload() {
		presenter.grantLocalStoragePermissionForAutoUpload()
	}

	override fun disableAutoUpload() {
		settingsFragment().disableAutoUpload()
	}

	override fun snackbarView(): View = settingsFragment().rootView()

	override fun onMicrosoftDisclaimerAccepted() {
		presenter.restartApp()
	}

	override fun onMicrosoftDisclaimerRejected() {
		settingsFragment().deactivateMicrosoftWorkaround()
	}
}
