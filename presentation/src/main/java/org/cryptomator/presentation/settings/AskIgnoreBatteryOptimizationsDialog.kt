package org.cryptomator.presentation.settings

import android.content.DialogInterface
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import org.cryptomator.generator.Dialog
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.DialogAskIgnoreBatteryOptimizationsBinding
import org.cryptomator.presentation.ui.dialog.BaseDialog

@Dialog
class AskIgnoreBatteryOptimizationsDialog : BaseDialog<SettingsActivity, DialogAskIgnoreBatteryOptimizationsBinding>(DialogAskIgnoreBatteryOptimizationsBinding::inflate) {

	public override fun setupDialog(builder: AlertDialog.Builder): android.app.Dialog {
		return builder //
			.setTitle(R.string.dialog_ask_ignore_battery_optimizations_title) //
			.setPositiveButton(getString(R.string.dialog_ask_ignore_battery_optimizations_neutral_button)) { _: DialogInterface, _: Int -> answer(openSettings = true, askAgain = true) } //
			.setNegativeButton(getString(R.string.dialog_ask_ignore_battery_optimizations_negative_button)) { _: DialogInterface, _: Int -> answer(openSettings = false, askAgain = !binding.cbAskIgnoreBatteryOptimizations.isChecked) } //
			.create()
	}

	public override fun setupView() {
		binding.tvAskIgnoreBatteryOptimizations.text = String.format(
			getString(R.string.dialog_ask_ignore_battery_optimizations_hint), //
			getString(R.string.app_name), //
			getString(R.string.dialog_ask_ignore_battery_optimizations_neutral_button) //
		)
	}

	override fun onCancel(dialog: DialogInterface) {
		super.onCancel(dialog)
		answer(openSettings = false, askAgain = true)
	}

	private fun answer(openSettings: Boolean, askAgain: Boolean) {
		parentFragmentManager.setFragmentResult(ANSWER, Bundle().apply {
			putBoolean(OPEN_SETTINGS, openSettings)
			putBoolean(ASK_AGAIN, askAgain)
		})
	}

	companion object {

		const val ANSWER = "askIgnoreBatteryOptimizationsAnswer"
		const val OPEN_SETTINGS = "openSettings"
		const val ASK_AGAIN = "askAgain"
	}
}
