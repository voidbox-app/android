package org.cryptomator.presentation.ui.bottomsheet

import android.content.Context
import android.os.Bundle
import org.cryptomator.generator.BottomSheet
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.DialogBottomSheetVaultActionBinding
import org.cryptomator.presentation.model.CloudFolderModel

@BottomSheet(R.layout.dialog_bottom_sheet_vault_action)
class VaultContentActionBottomSheet : BaseBottomSheet<VaultContentActionBottomSheet.Callback, DialogBottomSheetVaultActionBinding>(DialogBottomSheetVaultActionBinding::inflate) {

	interface Callback {

		fun onCreateNewFolderClicked()
		fun onUploadFilesClicked(folder: CloudFolderModel)
		fun onCreateNewTextFileClicked()
	}

	override fun setupView() {
		val folder = requireArguments().getSerializable(FOLDER_ARG) as CloudFolderModel

		binding.title.text = title(requireContext(), folder)

		binding.createNewFolder.setOnClickListener {
			callback?.onCreateNewFolderClicked()
			dismiss()
		}
		binding.uploadFiles.setOnClickListener {
			callback?.onUploadFilesClicked(folder)
			dismiss()
		}
		binding.createNewTextFile.setOnClickListener {
			callback?.onCreateNewTextFileClicked()
			dismiss()
		}
	}

	companion object {

		private const val FOLDER_ARG = "folder"
		fun newInstance(folder: CloudFolderModel): VaultContentActionBottomSheet {
			val dialog = VaultContentActionBottomSheet()
			val args = Bundle()
			args.putSerializable(FOLDER_ARG, folder)
			dialog.arguments = args
			return dialog
		}

		fun title(context: Context, folder: CloudFolderModel): String =
			context.getString(R.string.screen_file_browser_actions_title, folderPath(folder))

		private fun folderPath(folder: CloudFolderModel): String {
			val vault = folder.vault()
			return if (vault == null) {
				folder.path
			} else {
				vault.path + folder.path
			}
		}
	}
}
