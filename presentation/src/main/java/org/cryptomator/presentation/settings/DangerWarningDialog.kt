package org.cryptomator.presentation.settings

import android.content.DialogInterface
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import org.cryptomator.generator.Dialog
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.DialogDangerWarningBinding
import org.cryptomator.presentation.ui.dialog.BaseDialog

@Dialog
class DangerWarningDialog : BaseDialog<SettingsActivity, DialogDangerWarningBinding>(DialogDangerWarningBinding::inflate) {

	private val warning: DangerWarning
		get() = DangerWarning.valueOf(checkNotNull(requireArguments().getString(WARNING)))

	override val themeOverlay: Int
		get() = R.style.AppTheme_Dialog_Centered

	public override fun setupDialog(builder: AlertDialog.Builder): android.app.Dialog {
		builder //
			.setIcon(R.drawable.ic_warning) //
			.setTitle(warning.title) //
			.setPositiveButton(warning.confirmButton) { _: DialogInterface, _: Int -> answer(confirmed = true) } //
			.setNegativeButton(R.string.dialog_button_cancel) { _: DialogInterface, _: Int -> answer(confirmed = false) }
		return builder.create()
	}

	public override fun setupView() {
		binding.tvDangerWarningMessage.setText(warning.message)
	}

	override fun onCancel(dialog: DialogInterface) {
		super.onCancel(dialog)
		answer(confirmed = false)
	}

	private fun answer(confirmed: Boolean) {
		parentFragmentManager.setFragmentResult(ANSWER, Bundle().apply {
			putString(WARNING, warning.name)
			putBoolean(CONFIRMED, confirmed)
		})
	}

	companion object {

		const val ANSWER = "dangerWarningAnswer"
		const val WARNING = "warning"
		const val CONFIRMED = "confirmed"

		fun newInstance(warning: DangerWarning): DangerWarningDialog {
			val dialog = DangerWarningDialog()
			dialog.arguments = Bundle().apply { putString(WARNING, warning.name) }
			return dialog
		}
	}
}
