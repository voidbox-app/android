package org.cryptomator.presentation.editor

import android.net.Uri
import android.os.Parcelable
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.launch
import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.ParentFolderIsNullException
import org.cryptomator.domain.usecases.CancelSignal
import org.cryptomator.domain.usecases.ProgressAware
import org.cryptomator.domain.usecases.cloud.UploadFile
import org.cryptomator.domain.usecases.cloud.UploadFilesUseCase
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.presenter.UriBasedDataSource
import org.cryptomator.presentation.screen.OperationRunner
import org.cryptomator.presentation.screen.ScreenArguments
import org.cryptomator.presentation.screen.VaultContentState
import org.cryptomator.presentation.screen.VaultContentViewModel
import org.cryptomator.presentation.util.ContentResolverUtil
import org.cryptomator.presentation.util.FileUtil
import org.cryptomator.presentation.util.VaultLockWatcher
import org.cryptomator.util.file.FileCacheUtils
import java.util.concurrent.atomic.AtomicReference

data class TextEditorState(
	val pendingFieldContent: FieldContent? = null,
	val saving: Boolean = false,
	val askingUnsavedChanges: Boolean = false,
	val search: Search = Search(),
	val error: Throwable? = null,
	val saved: Boolean = false,
	override val closedByLock: Boolean = false,
) : VaultContentState {

	data class Search(val query: String? = null, val position: Int = 0)
}

/** Plain classes on purpose: a data class would print the text, and so would the state that holds it. */
sealed interface FieldContent {

	class FileText(val text: String) : FieldContent

	/** The state of the field of the screen before a re-creation, with its undo history. Kept in memory only. */
	class Snapshot(val state: Parcelable) : FieldContent
}

class TextEditorViewModel @AssistedInject constructor(
	@Assisted private val fileKey: String,
	private val screenArguments: ScreenArguments,
	private val uploadFiles: UploadFilesUseCase,
	private val fileCacheUtils: FileCacheUtils,
	private val fileUtil: FileUtil,
	private val contentResolverUtil: ContentResolverUtil,
	vaultLockWatcher: VaultLockWatcher,
	operations: OperationRunner,
) : VaultContentViewModel<TextEditorState>(TextEditorState(), operations, vaultLockWatcher) {

	@AssistedFactory
	interface Factory {

		fun create(fileKey: String): TextEditorViewModel
	}

	@Volatile
	private var file = screenArguments.get(fileKey) as CloudFileModel?

	val fileName: String?
		get() = file?.name

	private var original: String? = null

	// a save takes its text from here when it starts, so that a lock can clear the text of a save still in the queue
	private val textToSave = AtomicReference<String?>()
	private val currentPlaintextFile = AtomicReference<Uri?>()

	init {
		val opened = file
		if (opened == null) {
			onVaultLocked()
		} else {
			closeWhenLocked(opened)
		}
		if (!current.closedByLock) {
			readFile()
		}
	}

	private fun readFile() {
		viewModelScope.launch {
			attempt {
				runFileWork { fileCacheUtils.read(checkNotNull(contentResolverUtil.openInputStream(fileUtil.contentUriFor(openedFile())))) }
			}.onSuccess { text ->
				original = text
				updateUnlessLocked { it.copy(pendingFieldContent = FieldContent.FileText(text)) }
			}.onFailure { error ->
				updateUnlessLocked { it.copy(error = error) }
			}
		}
	}

	fun fieldContentTaken() = updateUnlessLocked { it.copy(pendingFieldContent = null) }

	fun keepField(state: Parcelable) {
		if (fieldHasItsText) {
			updateUnlessLocked { it.copy(pendingFieldContent = FieldContent.Snapshot(state)) }
		}
	}

	fun keepSearch(query: String, position: Int) = updateUnlessLocked { it.copy(search = TextEditorState.Search(query, position)) }

	fun askBeforeClosing(text: String): Boolean {
		val ask = hasUnsavedChanges(text)
		if (ask) {
			updateUnlessLocked { it.copy(askingUnsavedChanges = true) }
		}
		return ask
	}

	fun unsavedChangesDiscarded() = updateUnlessLocked { it.copy(askingUnsavedChanges = false) }

	fun save(text: String) {
		updateUnlessLocked { it.copy(askingUnsavedChanges = false) }
		if (current.saving || current.saved || !fieldHasItsText || !hasUnsavedChanges(text)) {
			return
		}
		textToSave.set(text)
		updateUnlessLocked { it.copy(saving = true) }
		viewModelScope.launch {
			attempt {
				runUseCase { signal -> upload(signal) }
			}.onSuccess {
				updateUnlessLocked { it.copy(saving = false, saved = true) }
			}.onFailure { error ->
				updateUnlessLocked { it.copy(saving = false, error = error) }
			}
		}
	}

	private fun upload(signal: CancelSignal) {
		val file = openedFile()
		val parent = file.parent ?: throw ParentFolderIsNullException(file.name)
		val plaintextFile = writePlaintextFile()
		currentPlaintextFile.set(plaintextFile)
		try {
			uploadFiles //
				.withParent(parent.toCloudNode()) //
				.andFiles(
					listOf(
						UploadFile.anUploadFile() //
							.withFileName(file.name) //
							.withDataSource(UriBasedDataSource.from(plaintextFile)) //
							.thatIsReplacing(true) //
							.build()
					)
				) //
				.execute(ProgressAware.NO_OP_PROGRESS_AWARE_UPLOAD, signal)
		} finally {
			fileCacheUtils.deleteTmpFile(plaintextFile)
			currentPlaintextFile.set(null)
		}
	}

	private fun openedFile(): CloudFileModel = file ?: throw CancellationException()

	private fun writePlaintextFile(): Uri {
		val text = textToSave.getAndSet(null) ?: throw CancellationException()
		return fileCacheUtils.tmpFile().withContent(text).create()
	}

	fun errorShown() = updateUnlessLocked { it.copy(error = null) }

	override fun discardContent() {
		deletePlaintextFile()
		file?.let { fileUtil.fileFor(it).delete() }
		dropFile()
		screenArguments.remove(fileKey)
	}

	override fun closedByLock(state: TextEditorState) = TextEditorState(saved = state.saved, closedByLock = true)

	fun editorFinished() = screenArguments.remove(fileKey)

	override fun onCleared() {
		super.onCleared()
		deletePlaintextFile()
		dropFile()
		update { it.copy(pendingFieldContent = null) }
	}

	private fun dropFile() {
		file = null
		original = null
		textToSave.set(null)
	}

	private val fieldHasItsText: Boolean
		get() = original != null && current.pendingFieldContent == null

	private fun hasUnsavedChanges(text: String): Boolean = original != null && original != text

	private fun deletePlaintextFile() {
		currentPlaintextFile.getAndSet(null)?.let(fileCacheUtils::deleteTmpFile)
	}
}
