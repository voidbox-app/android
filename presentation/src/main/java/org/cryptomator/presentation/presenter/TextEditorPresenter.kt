package org.cryptomator.presentation.presenter

import android.net.Uri
import org.cryptomator.domain.di.PerView
import org.cryptomator.domain.exception.ParentFolderIsNullException
import org.cryptomator.domain.usecases.cloud.UploadFile
import org.cryptomator.domain.usecases.cloud.UploadFilesUseCase
import org.cryptomator.domain.usecases.cloud.UploadResult
import org.cryptomator.domain.usecases.cloud.UploadState
import org.cryptomator.generator.InstanceState
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.ui.activity.view.TextEditorView
import org.cryptomator.presentation.util.ContentResolverUtil
import org.cryptomator.presentation.util.FileUtil
import org.cryptomator.util.file.FileCacheUtils
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject

@PerView
class TextEditorPresenter @Inject constructor( //
	private val fileCacheUtils: FileCacheUtils,  //
	private val fileUtil: FileUtil,  //
	private val contentResolverUtil: ContentResolverUtil,  //
	private val uploadFilesUseCase: UploadFilesUseCase,  //
	exceptionMappings: ExceptionHandlers
) : Presenter<TextEditorView>(exceptionMappings) {

	private val textFile = AtomicReference<CloudFileModel>()

	// the plaintext files written for saving; each is deleted when its save ends or the vault is locked
	private val saveFiles = mutableListOf<Uri>()
	private var closedByLock = false

	@JvmField
	@InstanceState
	var existingTextFileContent = AtomicReference("")

	@JvmField
	@InstanceState
	var didLoadFileContent = false

	@JvmField
	@InstanceState
	var lastFilterLocation = 0

	@JvmField
	@InstanceState
	var query: String? = null

	fun onBackPressed() {
		if (hasUnsavedChanges()) {
			view?.showUnsavedChangesDialog()
		} else {
			view?.performBackPressed()
		}
	}

	private fun hasUnsavedChanges(): Boolean {
		return existingTextFileContent.get() != view?.textFileContent
	}

	fun saveChanges() {
		if (closedByLock || !hasUnsavedChanges()) {
			return
		}
		view?.let {
			it.showProgress(ProgressModel.GENERIC)
			val saveFile = fileCacheUtils.tmpFile() //
				.withContent(it.textFileContent) //
				.create()
			saveFiles += saveFile
			uploadFile(textFile.get().name, saveFile)
		}
	}

	private fun uploadFile(fileName: String, saveFile: Uri) {
		textFile.get().parent?.let {
			uploadFilesUseCase //
				.withParent(it.toCloudNode()) //
				.andFiles(
					listOf( //
						UploadFile.anUploadFile() //
							.withFileName(fileName) //
							.withDataSource(UriBasedDataSource.from(saveFile)) //
							.thatIsReplacing(true) //
							.build() //
					)
				).run(object : DefaultProgressAwareResultHandler<UploadResult, UploadState>() {
					override fun onFinished() {
						// the upload has read the file by now, also when saving failed
						fileCacheUtils.deleteTmpFile(saveFile)
						saveFiles -= saveFile
						view?.showProgress(ProgressModel.COMPLETED)
						view?.finish()
						view?.showMessage(R.string.screen_text_editor_save_success)
					}

					override fun onError(e: Throwable) {
						view?.showProgress(ProgressModel.COMPLETED)
						showError(e)
					}
				})
		} ?: throw ParentFolderIsNullException(textFile.get().name)
	}

	fun loadFileContent() {
		// only load file content once since EditText retains its own instance state
		if (didLoadFileContent || closedByLock) {
			return
		}
		val textFileUri = fileUtil.contentUriFor(textFile.get())
		try {
			val data = contentResolverUtil.openInputStream(textFileUri)
			data?.let {
				existingTextFileContent.set(fileCacheUtils.read(it))
				view?.displayTextFileContent(existingTextFileContent.get())
				didLoadFileContent = true
			}
		} catch (e: IOException) {
			showError(e)
		}
	}

	fun setTextFile(textFile: CloudFileModel) {
		this.textFile.set(textFile)
	}

	/**
	 * The vault of the edited file is locked: its key is gone, so the text cannot be saved any more, and unsaved edits
	 * are dropped without asking. A save still running is stopped and the plaintext files written for saving are
	 * deleted, as is the decrypted copy the text was read from (the app empties the decrypted folder only when the last
	 * vault is locked). The original text kept for the unsaved-changes check and the search state are cleared, so the
	 * fields saved as instance state hold nothing of the file. Afterwards the file is neither read nor saved.
	 */
	fun discardAfterLock() {
		closedByLock = true
		uploadFilesUseCase.unsubscribe()
		saveFiles.forEach { fileCacheUtils.deleteTmpFile(it) }
		saveFiles.clear()
		textFile.get()?.let { fileUtil.fileFor(it).delete() }
		existingTextFileContent.set("")
		query = null
		lastFilterLocation = 0
	}

	init {
		unsubscribeOnDestroy(uploadFilesUseCase)
	}
}
