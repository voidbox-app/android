package org.cryptomator.presentation.editor

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.cryptomator.presentation.R
import org.cryptomator.presentation.ui.dialog.DialogWindowProtection

class UnsavedChangesDialog : DialogFragment() {

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		isCancelable = false
	}

	override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
		return MaterialAlertDialogBuilder(requireContext()) //
			.setTitle(R.string.dialog_unsaved_changes_title) //
			.setMessage(R.string.dialog_unsaved_changes_message) //
			.setPositiveButton(R.string.dialog_unsaved_changes_save) { _: DialogInterface?, _: Int -> answer(save = true) } //
			.setNegativeButton(R.string.dialog_unsaved_changes_discard) { _: DialogInterface?, _: Int -> answer(save = false) } //
			.create()
			.also { DialogWindowProtection.protect(it, requireContext()) }
	}

	private fun answer(save: Boolean) {
		parentFragmentManager.setFragmentResult(ANSWER, Bundle().apply { putBoolean(SAVE, save) })
	}

	companion object {

		const val ANSWER = "unsavedChangesAnswer"
		const val SAVE = "save"
	}
}
