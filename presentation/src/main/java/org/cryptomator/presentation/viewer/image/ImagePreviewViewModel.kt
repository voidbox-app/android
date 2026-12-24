package org.cryptomator.presentation.viewer.image

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.MissingCryptorException
import org.cryptomator.domain.usecases.CancelSignal
import org.cryptomator.domain.usecases.CopyDataUseCase
import org.cryptomator.domain.usecases.DownloadFile
import org.cryptomator.domain.usecases.ProgressAware
import org.cryptomator.domain.usecases.cloud.DeleteNodesUseCase
import org.cryptomator.domain.usecases.cloud.DownloadFilesUseCase
import org.cryptomator.presentation.R
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.ImagePreviewFilesStore
import org.cryptomator.presentation.screen.OperationRunner
import org.cryptomator.presentation.screen.ScreenArguments
import org.cryptomator.presentation.screen.VaultContentState
import org.cryptomator.presentation.screen.VaultContentViewModel
import org.cryptomator.presentation.util.ContentResolverUtil
import org.cryptomator.presentation.util.FileUtil
import org.cryptomator.presentation.util.OpenOnFirstWrite
import org.cryptomator.presentation.util.VaultLockWatcher
import org.cryptomator.util.ExceptionUtil
import timber.log.Timber
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * [images] are the pages, in their order. A deleted image stays among them as [pendingRemoval] until the screen has
 * removed its page: Android restores the pages by position, so the list must not change behind them.
 */
data class ImagePreviewState(
	val images: List<ViewedImage> = emptyList(),
	val controlsHidden: Boolean = false,
	val askingToDelete: Int? = null,
	val deleting: Boolean = false,
	val pendingRemoval: Int? = null,
	val exportRequest: Int? = null,
	@StringRes val message: Int? = null,
	val error: Throwable? = null,
	val allDeleted: Boolean = false,
	override val closedByLock: Boolean = false,
) : VaultContentState {

	fun image(index: Int): ViewedImage? = images.find { it.index == index }
}

/** [index] is the image's place in the opened list. Plain classes on purpose: a data class would print the URI, which names the file. */
class ViewedImage(val index: Int, val file: CloudFileModel, val copy: DecryptedCopy = DecryptedCopy.Absent, val heavyChoice: HeavyChoice? = null) {

	fun withCopy(copy: DecryptedCopy) = ViewedImage(index, file, copy, heavyChoice)

	fun withHeavyChoice(choice: HeavyChoice) = ViewedImage(index, file, copy, choice)
}

sealed interface DecryptedCopy {

	data object Absent : DecryptedCopy

	data object Downloading : DecryptedCopy

	data object Unavailable : DecryptedCopy

	class Available(val uri: Uri) : DecryptedCopy
}

class ImagePreviewViewModel @AssistedInject constructor(
	@Assisted private val imageListKey: String,
	private val screenArguments: ScreenArguments,
	private val downloadFiles: DownloadFilesUseCase,
	private val deleteNodes: DeleteNodesUseCase,
	private val copyData: CopyDataUseCase,
	private val fileUtil: FileUtil,
	private val contentResolverUtil: ContentResolverUtil,
	vaultLockWatcher: VaultLockWatcher,
	operations: OperationRunner,
) : VaultContentViewModel<ImagePreviewState>(ImagePreviewState(), operations, vaultLockWatcher) {

	@AssistedFactory
	interface Factory {

		fun create(imageListKey: String): ImagePreviewViewModel
	}

	private var listedFiles: List<CloudFileModel> = emptyList()
	private var openedIndex = 0
	private val downloads = HashMap<Int, Job>()

	// looked up on every use: once a lock has dropped the list, nothing may be read from it
	private val imageList: ImagePreviewFilesStore?
		get() = screenArguments.get(imageListKey) as ImagePreviewFilesStore?

	init {
		val list = imageList
		if (list == null) {
			// after process death, or if the vault was locked before the viewer started
			onVaultLocked()
		} else {
			listedFiles = list.cloudFileModels
			openedIndex = list.index
			closeWhenLocked(listedFiles[openedIndex])
			updateUnlessLocked { it.copy(images = remainingImages(list), pendingRemoval = list.pendingRemoval) }
		}
	}

	/** The file browser has already downloaded the image it opens, and only a downloaded image can await its export. */
	private fun remainingImages(list: ImagePreviewFilesStore): List<ViewedImage> = list.cloudFileModels.mapIndexed { index, file ->
		val downloaded = (index == list.index || index == list.awaitedExport) && fileUtil.fileFor(file).exists()
		if (downloaded) ViewedImage(index, file, DecryptedCopy.Available(fileUtil.contentUriFor(file))) else ViewedImage(index, file)
	}.filter { it.index !in list.deletedImages }

	/** The page shown until the pager restores its own: the opened image, or the next one if it was deleted. */
	fun firstPage(): Int = current.images.indexOfFirst { it.index >= openedIndex }.let { if (it < 0) current.images.lastIndex else it }

	fun toggleControls() = updateUnlessLocked { it.copy(controlsHidden = !it.controlsHidden) }

	fun keepHeavyChoice(index: Int, choice: HeavyChoice) = updateUnlessLocked { state -> state.withImage(index) { it.withHeavyChoice(choice) } }

	fun download(index: Int) {
		if (current.image(index)?.copy != DecryptedCopy.Absent || index == current.pendingRemoval) {
			return
		}
		updateUnlessLocked { it.withCopy(index, DecryptedCopy.Downloading) }
		downloads[index] = viewModelScope.launch {
			attempt {
				runUseCase { signal -> downloadCopy(index, signal) }
			}.onSuccess { uri ->
				updateUnlessLocked { it.withCopy(index, uri?.let(DecryptedCopy::Available) ?: DecryptedCopy.Unavailable) }
			}.onFailure { error ->
				updateUnlessLocked { it.withFailedDownload(index, error) }
			}
		}
	}

	/**
	 * A download still waiting for a thread must not hold up the pages that are still wanted. A failure is forgotten here,
	 * so that coming back to the page tries again, while a page re-created with the screen finds it and shows it.
	 */
	fun pageLeft(index: Int) {
		downloads.remove(index)?.cancel()
		if (current.image(index)?.copy !is DecryptedCopy.Available) {
			updateUnlessLocked { it.withCopy(index, DecryptedCopy.Absent) }
		}
	}

	/** Returns null if the download left no copy, for example because the system cleared the cache. */
	private fun downloadCopy(index: Int, signal: CancelSignal): Uri? {
		val file = fileOf(index)
		var created = false
		try {
			downloadFiles //
				.withDownloadFiles(
					listOf(
						DownloadFile.Builder() //
							.setDownloadFile(file.toCloudNode()) //
							.setDataSink(OpenOnFirstWrite { newCopy(file, signal).also { created = true } }) //
							.build()
					)
				) //
				.execute(ProgressAware.NO_OP_PROGRESS_AWARE_DOWNLOAD, signal)
		} catch (e: Exception) {
			// after a cancellation a new download may already be writing the same file
			val replaced = signal.isCancelled && (current.image(index)?.copy ?: DecryptedCopy.Absent) != DecryptedCopy.Absent
			if (created && !replaced) {
				fileUtil.fileFor(file).delete()
			}
			throw e
		}
		val copy = fileUtil.fileFor(file)
		if (file.size == 0L && !copy.exists()) {
			// the download of an empty file writes nothing
			newCopy(file, signal).close()
		}
		return if (copy.exists()) fileUtil.contentUriFor(file) else null
	}

	/** The second check: a lock during the creation may already have deleted the copies. */
	private fun newCopy(file: CloudFileModel, signal: CancelSignal): OutputStream {
		if (signal.isCancelled) {
			throw CancellationException()
		}
		val copy = fileUtil.newDecryptedData(file)
		if (signal.isCancelled) {
			copy.close()
			fileUtil.fileFor(file).delete()
			throw CancellationException()
		}
		return copy
	}

	private fun ImagePreviewState.withFailedDownload(index: Int, error: Throwable): ImagePreviewState = when {
		// a stream closed on purpose is no failure
		ExceptionUtil.contains(error, IOException::class.java, ExceptionUtil.thatContainsMessage("Stream Closed")) -> withCopy(index, DecryptedCopy.Absent)
		// the lock closes the viewer with its pages
		ExceptionUtil.contains(error, MissingCryptorException::class.java) -> withCopy(index, DecryptedCopy.Absent).copy(error = error)
		else -> withCopy(index, DecryptedCopy.Unavailable).copy(error = error)
	}

	private fun ImagePreviewState.withCopy(index: Int, copy: DecryptedCopy): ImagePreviewState = withImage(index) { it.withCopy(copy) }

	private fun ImagePreviewState.withImage(index: Int, change: (ViewedImage) -> ViewedImage): ImagePreviewState =
		copy(images = images.map { if (it.index == index) change(it) else it })

	fun askBeforeDeleting(index: Int) {
		if (current.askingToDelete == null && !current.deleting && current.pendingRemoval == null && !current.allDeleted) {
			updateUnlessLocked { it.copy(askingToDelete = index) }
		}
	}

	fun deletionDeclined() = updateUnlessLocked { it.copy(askingToDelete = null) }

	fun delete() {
		val index = current.askingToDelete ?: return
		updateUnlessLocked { it.copy(askingToDelete = null, deleting = true) }
		viewModelScope.launch {
			attempt {
				runUseCase { signal -> deleteNodes.withCloudNodes(listOf(fileOf(index).toCloudNode())).execute(signal) }
			}.onSuccess {
				updateUnlessLocked {
					if (it.images.size > 1) it.copy(deleting = false, pendingRemoval = index) else it.copy(deleting = false, allDeleted = true)
				}
				imageList?.pendingRemoval = current.pendingRemoval
			}.onFailure { error ->
				Timber.tag("ImagePreviewViewModel").e(error, "Failed to delete preview image")
				updateUnlessLocked { it.copy(deleting = false, error = error) }
			}
		}
	}

	fun deletedImageRemoved() {
		imageList?.run {
			deletedImages += setOfNotNull(pendingRemoval)
			pendingRemoval = null
		}
		updateUnlessLocked { state -> state.copy(images = state.images.filter { it.index != state.pendingRemoval }, pendingRemoval = null) }
	}

	fun export(index: Int) {
		val list = imageList ?: return
		if (list.awaitedExport == null && current.exportRequest == null && current.image(index)?.copy is DecryptedCopy.Available) {
			updateUnlessLocked { it.copy(exportRequest = index) }
		}
	}

	fun exportRequestLaunched() {
		imageList?.awaitedExport = current.exportRequest
		updateUnlessLocked { it.copy(exportRequest = null) }
	}

	fun copyName(index: Int): String = fileUtil.fileFor(fileOf(index)).name

	fun onExportTargetChosen(target: Uri?) {
		val list = imageList ?: return
		val index = list.awaitedExport ?: return
		list.awaitedExport = null
		if (target == null) {
			return
		}
		viewModelScope.launch {
			attempt {
				runUseCase { signal -> copyTo(target, index, signal) }
			}.onSuccess {
				updateUnlessLocked { it.copy(message = R.string.screen_file_browser_msg_file_exported) }
			}.onFailure { error ->
				updateUnlessLocked { it.copy(error = error) }
			}
		}
	}

	private fun copyTo(target: Uri, index: Int, signal: CancelSignal) {
		val image = current.image(index) ?: throw CancellationException()
		val copy = image.copy as? DecryptedCopy.Available ?: throw FatalBackendException("The decrypted copy is gone")
		contentResolverUtil.openInputStream(copy.uri).use { source ->
			contentResolverUtil.openOutputStream(target).use { sink ->
				if (source == null || sink == null) {
					throw FatalBackendException("Input- or OutputStream is null")
				}
				copyData.withSource(source.stoppedByLock()).andTarget(sink).execute(signal)
			}
		}
	}

	private fun InputStream.stoppedByLock(): InputStream = object : FilterInputStream(this) {

		override fun read(b: ByteArray, off: Int, len: Int): Int = if (current.closedByLock) throw CancellationException() else super.read(b, off, len)
	}

	fun messageShown() = updateUnlessLocked { it.copy(message = null) }

	fun errorShown() = updateUnlessLocked { it.copy(error = null) }

	private fun fileOf(index: Int): CloudFileModel = current.image(index)?.file ?: throw CancellationException()

	/**
	 * The app empties the decrypted folder only when the last vault is locked. Copies are named by file name only, so a
	 * same-named copy of another vault's file goes too; that one is downloaded again when needed.
	 */
	override fun discardContent() {
		listedFiles.forEach { fileUtil.fileFor(it).delete() }
		listedFiles = emptyList()
		screenArguments.remove(imageListKey)
	}

	override fun closedByLock(state: ImagePreviewState) = ImagePreviewState(controlsHidden = state.controlsHidden, allDeleted = state.allDeleted, closedByLock = true)

	fun viewerFinished() = screenArguments.remove(imageListKey)

	override fun onCleared() {
		super.onCleared()
		listedFiles = emptyList()
		update { it.copy(images = emptyList()) }
	}
}
