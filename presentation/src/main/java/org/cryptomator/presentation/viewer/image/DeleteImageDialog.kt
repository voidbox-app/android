package org.cryptomator.presentation.viewer.image

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.DialogConfirmDeleteCloudNodeBinding
import org.cryptomator.presentation.ui.dialog.DialogWindowProtection

/** Takes the image's name from the ViewModel: as an argument it would reach the saved state, which Android stores outside the app. */
class DeleteImageDialog : DialogFragment() {

	private val viewModel: ImagePreviewViewModel by activityViewModels()

	override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
		val state = viewModel.state.value
		val content = DialogConfirmDeleteCloudNodeBinding.inflate(LayoutInflater.from(requireContext()))
		content.tvMessage.setText(R.string.dialog_confirm_delete_file_message)
		return MaterialAlertDialogBuilder(requireContext()) //
			.setTitle(state.askingToDelete?.let(state::image)?.file?.name) //
			.setView(content.root) //
			.setPositiveButton(R.string.dialog_confirm_delete_positive_button) { _: DialogInterface?, _: Int -> answer(delete = true) } //
			.setNegativeButton(R.string.dialog_confirm_delete_negative_button) { _: DialogInterface?, _: Int -> answer(delete = false) } //
			.create()
			.also { DialogWindowProtection.protect(it, requireContext()) }
	}

	override fun onCancel(dialog: DialogInterface) = answer(delete = false)

	private fun answer(delete: Boolean) {
		parentFragmentManager.setFragmentResult(ANSWER, Bundle().apply { putBoolean(DELETE, delete) })
	}

	companion object {

		const val ANSWER = "deleteImageAnswer"
		const val DELETE = "delete"
	}
}
