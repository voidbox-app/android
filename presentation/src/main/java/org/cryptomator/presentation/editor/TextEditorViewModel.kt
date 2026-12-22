package org.cryptomator.presentation.editor

import android.net.Uri
import android.os.Parcelable
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.cancelChildren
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
import org.cryptomator.presentation.screen.ScreenViewModel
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
	val closedByLock: Boolean = false,
) {

	data class Search(val query: String? = null, val position: Int = 0)
}

/** Plain classes on purpose: a data class would print the text, and so would the state that holds it. */
sealed interface FieldContent {

	class FileText(val text: String) : FieldContent

	/** The state of the field of the screen before a re-creation, with its undo history. Kept in memory only. */
	class Snapshot(val state: Parcelable) : FieldContent
}

class TextEditorViewModel @AssistedInject constructor(
	@Assisted private val file: CloudFileModel,
	private val uploadFiles: UploadFilesUseCase,
	private val fileCacheUtils: FileCacheUtils,
	private val fileUtil: FileUtil,
	private val contentResolverUtil: ContentResolverUtil,
	private val vaultLockWatcher: VaultLockWatcher,
	operations: OperationRunner,
) : ScreenViewModel<TextEditorState>(TextEditorState(), operations) {

	@AssistedFactory
	interface Factory {

		fun create(file: CloudFileModel): TextEditorViewModel
	}

	private var original: String? = null

	// a save takes its text from here when it starts, so that a lock can clear the text of a save still in the queue
	private val textToSave = AtomicReference<String?>()
	private val currentPlaintextFile = AtomicReference<Uri?>()

	init {
		vaultLockWatcher.start(file, ::onVaultLocked)
		if (vaultLockWatcher.isVaultLocked(file)) {
			onVaultLocked()
		} else {
			readFile()
		}
	}

	private fun readFile() {
		viewModelScope.launch {
			attempt {
				runFileWork { fileCacheUtils.read(checkNotNull(contentResolverUtil.openInputStream(fileUtil.contentUriFor(file)))) }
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

	private fun writePlaintextFile(): Uri {
		val text = textToSave.getAndSet(null) ?: throw CancellationException()
		return fileCacheUtils.tmpFile().withContent(text).create()
	}

	fun errorShown() = updateUnlessLocked { it.copy(error = null) }

	fun onVaultLocked() {
		if (current.closedByLock) {
			return
		}
		vaultLockWatcher.stop()
		viewModelScope.coroutineContext.cancelChildren()
		deletePlaintextFile()
		fileUtil.fileFor(file).delete()
		dropTexts()
		update { TextEditorState(saved = it.saved, closedByLock = true) }
	}

	override fun onCleared() {
		vaultLockWatcher.stop()
		deletePlaintextFile()
		dropTexts()
		update { it.copy(pendingFieldContent = null) }
	}

	private fun dropTexts() {
		original = null
		textToSave.set(null)
	}

	private val fieldHasItsText: Boolean
		get() = original != null && current.pendingFieldContent == null

	private fun hasUnsavedChanges(text: String): Boolean = original != null && original != text

	private fun updateUnlessLocked(change: (TextEditorState) -> TextEditorState) = update { if (it.closedByLock) it else change(it) }

	private fun deletePlaintextFile() {
		currentPlaintextFile.getAndSet(null)?.let(fileCacheUtils::deleteTmpFile)
	}
}
