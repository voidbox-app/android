package org.cryptomator.presentation.ui.dialog

import android.content.DialogInterface
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.os.BundleCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.cryptomator.generator.Dialog
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.DialogUploadLoadingBinding
import org.cryptomator.presentation.databinding.ItemUploadResultFileBinding
import org.cryptomator.presentation.databinding.ItemUploadResultGroupHeaderBinding
import org.cryptomator.presentation.databinding.ItemUploadResultShowMoreBinding
import org.cryptomator.presentation.databinding.ItemUploadResultSingleFileBinding
import org.cryptomator.presentation.databinding.ViewDialogErrorBinding
import org.cryptomator.presentation.model.FailedUploadModel
import org.cryptomator.presentation.model.FailureReasonModel
import org.cryptomator.presentation.model.FileProgressStateModel
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.model.ProgressStateModel
import org.cryptomator.presentation.model.UploadResultModel
import org.cryptomator.presentation.ui.activity.BaseActivity
import org.cryptomator.presentation.ui.activity.StaysOnRecreation
import org.cryptomator.presentation.util.ResourceHelper

/**
 * Shows the progress of an upload. If some of its files failed, it stays open and turns into the result: how many files
 * failed, how many were uploaded and which files failed, by reason.
 */
@Dialog
class UploadCloudFileDialog : BaseProgressErrorDialog<UploadCloudFileDialog.Callback, DialogUploadLoadingBinding>(DialogUploadLoadingBinding::inflate), StaysOnRecreation {

	private var numberOfFileCurrentlyUploaded = 0
	private var encryptionProgressMeansTheNextFileIsUploaded = true

	private var result: UploadResultModel? = null
	private val unfoldedGroups = HashSet<FailureReasonModel>()
	private var verticalInset = 0

	interface Callback {

		fun onUploadCanceled()

		/** The user has seen which files failed. */
		fun onUploadResultClosed()
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		savedInstanceState?.let { state ->
			result = BundleCompat.getSerializable(state, STATE_RESULT, UploadResultModel::class.java)
			BundleCompat.getSerializable(state, STATE_UNFOLDED_GROUPS, HashSet::class.java)?.filterIsInstanceTo(unfoldedGroups)
		}
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		// a state that is too large crashes the app when the screen is left; such a result isn't shown again
		outState.putSerializable(STATE_RESULT, result?.takeIf { it.failed.size <= MOST_FILES_KEPT_IN_STATE })
		outState.putSerializable(STATE_UNFOLDED_GROUPS, HashSet(unfoldedGroups))
	}

	/** A result has to stay until the user has seen it, also when the screen is created anew. */
	override fun staysOnRecreation(): Boolean = result != null

	fun showResult(result: UploadResultModel) {
		this.result = result
		if (dialog != null) {
			renderResult(result)
		}
	}

	/**
	 * The distance to the screen edges is fixed when the dialog is built. On a screen that isn't created anew when it
	 * is rotated, the result is shown in a new dialog to get the distance of the new orientation.
	 */
	override fun onConfigurationChanged(newConfig: Configuration) {
		super.onConfigurationChanged(newConfig)
		val result = result ?: return
		if (resources.getDimensionPixelSize(R.dimen.dialog_upload_vertical_inset) != verticalInset) {
			val successor = newInstance(numberOfUploadedFiles())
			successor.result = result
			successor.unfoldedGroups.addAll(unfoldedGroups)
			(activity as BaseActivity<*>?)?.showDialog(successor)
		}
	}

	override fun onCancel(dialog: DialogInterface) {
		super.onCancel(dialog)
		if (result != null) {
			closeResult()
		}
	}

	private fun closeResult() {
		(activity as BaseActivity<*>?)?.closeDialog()
		callback?.onUploadResultClosed()
	}

	private fun renderResult(result: UploadResultModel) {
		val dialog = dialog as AlertDialog? ?: return
		enableOrientationChange(true)
		dialog.setCancelable(true)
		dialog.setCanceledOnTouchOutside(false)
		dialog.setTitle(resources.getQuantityString(R.plurals.dialog_upload_result_title, result.failed.size, result.failed.size))
		dialog.getButton(android.app.Dialog.BUTTON_NEUTRAL)?.visibility = View.GONE
		dialog.getButton(android.app.Dialog.BUTTON_POSITIVE)?.let { okButton ->
			okButton.visibility = View.VISIBLE
			okButton.setOnClickListener { closeResult() }
		}
		binding.svUploadProgress.visibility = View.GONE
		binding.tvUploadResultSummary.visibility = View.VISIBLE
		binding.tvUploadResultSummary.text = resources.getQuantityString(R.plurals.dialog_upload_result_summary, result.total, result.uploaded, result.total)
		binding.svUploadResult.visibility = View.VISIBLE
		renderFailedFiles(result)
	}

	private fun renderFailedFiles(result: UploadResultModel) {
		val list = binding.llUploadResult
		list.removeAllViews()
		result.failed.singleOrNull()?.let { file ->
			val row = ItemUploadResultSingleFileBinding.inflate(layoutInflater, list, true)
			row.ivFileIcon.setImageResource(file.iconResource)
			row.tvFileName.text = file.fileName
			row.tvReason.text = file.reason.text(requireContext())
			return
		}
		result.failedByReason().forEach { (reason, files) -> renderGroup(result, reason, files) }
	}

	private fun renderGroup(result: UploadResultModel, reason: FailureReasonModel, files: List<FailedUploadModel>) {
		val list = binding.llUploadResult
		val header = ItemUploadResultGroupHeaderBinding.inflate(layoutInflater, list, true)
		header.tvReason.text = reason.text(requireContext())
		header.tvCount.text = files.size.toString()
		val folded = files.size > LARGEST_GROUP_SHOWN_WHOLE && reason !in unfoldedGroups
		val shown = if (folded) files.take(FILES_OF_FOLDED_GROUP) else files
		shown.forEach { file ->
			val row = ItemUploadResultFileBinding.inflate(layoutInflater, list, true)
			row.ivFileIcon.setImageResource(file.iconResource)
			row.tvFileName.text = file.fileName
		}
		if (folded) {
			val showMore = ItemUploadResultShowMoreBinding.inflate(layoutInflater, list, true).btnShowMore
			showMore.text = getString(R.string.dialog_upload_result_show_more, files.size - shown.size)
			showMore.setOnClickListener {
				unfoldedGroups.add(reason)
				renderFailedFiles(result)
			}
		}
	}

	override fun onStart() {
		super.onStart()
		(dialog as AlertDialog?)?.getButton(android.app.Dialog.BUTTON_POSITIVE)?.visibility = View.GONE
		result?.let {
			renderResult(it)
			return
		}
		showProgress(ProgressModel.GENERIC)
		allowClosingDialog(false)
		enableOrientationChange(false)
		val dialog = dialog as AlertDialog?
		dialog?.let {
			val cancelButton = dialog.getButton(android.app.Dialog.BUTTON_NEUTRAL)
			cancelButton.setOnClickListener {
				callback?.onUploadCanceled()
				cancelButton.isEnabled = false
			}
		}
	}

	override fun setupDialog(builder: AlertDialog.Builder): android.app.Dialog {
		// leaves room for the list of failed files, above all in landscape
		verticalInset = resources.getDimensionPixelSize(R.dimen.dialog_upload_vertical_inset)
		(builder as? MaterialAlertDialogBuilder)?.setBackgroundInsetTop(verticalInset)?.setBackgroundInsetBottom(verticalInset)
		return builder //
			.setTitle(effectiveTitle()) //
			.setNeutralButton(getString(R.string.dialog_upload_file_cancel_button)) { _: DialogInterface?, _: Int -> } //
			.setPositiveButton(getString(R.string.dialog_upload_result_positive_button)) { _: DialogInterface?, _: Int -> } //
			.create()
	}

	private fun effectiveTitle(): String {
		return getString(R.string.dialog_upload_file_title)
	}

	override fun setupView() {}

	override fun showProgress(progress: ProgressModel) {
		if (result != null) {
			return
		}
		super.showProgress(progress)
		if (progress.state() === ProgressStateModel.COMPLETED) {
			dismissAllowingStateLoss()
		} else {
			updateRemainingFilesText(progress)
			if (progress.state().imageResourceId() != 0) {
				binding.llDialogIntermediateProgress.ivProgressIcon.setImageDrawable(ResourceHelper.getDrawable(progress.state().imageResourceId()))
			}
		}
	}

	private fun updateRemainingFilesText(progress: ProgressModel) {
		if (progress.state() is FileProgressStateModel) {
			updateRemainingFilesText(progress.state() as FileProgressStateModel)
		}
	}

	private fun updateRemainingFilesText(state: FileProgressStateModel) {
		if (state.`is`(FileProgressStateModel.ENCRYPTION)) {
			if (encryptionProgressMeansTheNextFileIsUploaded) {
				encryptionProgressMeansTheNextFileIsUploaded = false
				numberOfFileCurrentlyUploaded++
				binding.fileUpload.text = String.format(getString(R.string.dialog_upload_file_remaining), numberOfFileCurrentlyUploaded, numberOfUploadedFiles())
			}
		} else {
			encryptionProgressMeansTheNextFileIsUploaded = true
		}
	}

	private fun numberOfUploadedFiles(): Int {
		return requireArguments().getSerializable(ARG_NUMBER_OF_UPLOADED_FILES) as Int
	}

	override fun updateProgress(progress: Int) {
		binding.llDialogIntermediateProgress.pbDialog.progress = progress
	}

	override fun dialogProgressLayout(): LinearLayout {
		return binding.llDialogIntermediateProgress.llProgress
	}

	override fun dialogProgressTextView(): TextView {
		return binding.llDialogIntermediateProgress.tvProgress
	}

	override fun dialogErrorBinding(): ViewDialogErrorBinding {
		return binding.llDialogError
	}

	companion object {

		private const val ARG_NUMBER_OF_UPLOADED_FILES = "totalUploadingFiles"
		private const val STATE_RESULT = "result"
		private const val STATE_UNFOLDED_GROUPS = "unfoldedGroups"

		private const val LARGEST_GROUP_SHOWN_WHOLE = 5
		private const val FILES_OF_FOLDED_GROUP = 3
		private const val MOST_FILES_KEPT_IN_STATE = 500

		/**
		 * Turns the upload dialog the screen shows into the result, or shows the result in a new one.
		 */
		fun showResultIn(activity: BaseActivity<*>, result: UploadResultModel) {
			val uploadDialog = activity.currentDialog() as? UploadCloudFileDialog ?: newInstance(result.total).also { activity.showDialog(it) }
			uploadDialog.showResult(result)
		}

		fun newInstance(numberOfUploadedFiles: Int): UploadCloudFileDialog {
			val args = Bundle()
			args.putSerializable(ARG_NUMBER_OF_UPLOADED_FILES, numberOfUploadedFiles)
			val fragment = UploadCloudFileDialog()
			fragment.arguments = args
			return fragment
		}
	}
}
