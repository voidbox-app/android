package org.cryptomator.presentation.settings

import android.content.DialogInterface
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import org.cryptomator.generator.Dialog
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.DialogDangerWarningBinding
import org.cryptomator.presentation.ui.dialog.BaseDialog

@Dialog
class DangerWarningDialog : BaseDialog<DangerWarningDialog.Callback, DialogDangerWarningBinding>(DialogDangerWarningBinding::inflate) {

	interface Callback {

		fun onDangerConfirmed(preferenceKey: String)
	}

	override val themeOverlay: Int
		get() = R.style.AppTheme_Dialog_Centered

	public override fun setupDialog(builder: AlertDialog.Builder): android.app.Dialog {
		val arguments = requireArguments()
		val preferenceKey = requireNotNull(arguments.getString(PREFERENCE_KEY))
		builder //
			.setIcon(R.drawable.ic_warning) //
			.setTitle(arguments.getInt(TITLE)) //
			.setPositiveButton(arguments.getInt(CONFIRM_BUTTON)) { _: DialogInterface, _: Int -> callback?.onDangerConfirmed(preferenceKey) } //
			.setNegativeButton(R.string.dialog_button_cancel, null)
		return builder.create()
	}

	public override fun setupView() {
		binding.tvDangerWarningMessage.setText(requireArguments().getInt(MESSAGE))
	}

	companion object {

		private const val PREFERENCE_KEY = "preferenceKey"
		private const val TITLE = "title"
		private const val MESSAGE = "message"
		private const val CONFIRM_BUTTON = "confirmButton"

		fun newInstance(preferenceKey: String, @StringRes title: Int, @StringRes message: Int, @StringRes confirmButton: Int): DialogFragment {
			val dialog = DangerWarningDialog()
			dialog.arguments = Bundle().apply {
				putString(PREFERENCE_KEY, preferenceKey)
				putInt(TITLE, title)
				putInt(MESSAGE, message)
				putInt(CONFIRM_BUTTON, confirmButton)
			}
			return dialog
		}
	}
}
