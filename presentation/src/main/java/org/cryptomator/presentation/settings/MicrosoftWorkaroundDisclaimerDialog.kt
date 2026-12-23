package org.cryptomator.presentation.settings

import android.content.DialogInterface
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import org.cryptomator.generator.Dialog
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.DialogMicrosoftWorkaroundDisclaimerBinding
import org.cryptomator.presentation.ui.dialog.BaseDialog

@Dialog
class MicrosoftWorkaroundDisclaimerDialog : BaseDialog<SettingsActivity, DialogMicrosoftWorkaroundDisclaimerBinding>(DialogMicrosoftWorkaroundDisclaimerBinding::inflate) {

	public override fun setupDialog(builder: AlertDialog.Builder): android.app.Dialog {
		builder //
			.setTitle(R.string.dialog_microsoft_workaround_disclaimer_title) //
			.setPositiveButton(getString(R.string.dialog_microsoft_workaround_positive_button)) { _: DialogInterface, _: Int -> answer(accepted = true) } //
			.setNegativeButton(getString(R.string.dialog_microsoft_workaround_negative_button)) { _: DialogInterface, _: Int -> answer(accepted = false) }
		return builder.create()
	}

	public override fun setupView() {
		// empty
	}

	override fun onCancel(dialog: DialogInterface) {
		super.onCancel(dialog)
		answer(accepted = false)
	}

	private fun answer(accepted: Boolean) {
		parentFragmentManager.setFragmentResult(ANSWER, Bundle().apply { putBoolean(ACCEPTED, accepted) })
	}

	companion object {

		const val ANSWER = "microsoftWorkaroundDisclaimerAnswer"
		const val ACCEPTED = "accepted"
	}
}
