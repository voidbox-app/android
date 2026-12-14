package org.cryptomator.presentation.presenter

import android.content.Intent
import android.net.Uri
import org.cryptomator.data.repository.DispatchingCloudContentRepository
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudNode
import org.cryptomator.domain.di.PerView
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.MissingCryptorException
import org.cryptomator.domain.executor.PostExecutionThread
import org.cryptomator.domain.executor.ThreadExecutor
import org.cryptomator.domain.usecases.DownloadFile
import org.cryptomator.domain.usecases.CopyDataUseCase
import org.cryptomator.domain.usecases.cloud.DeleteNodesUseCase
import org.cryptomator.domain.usecases.cloud.DownloadFilesUseCase
import org.cryptomator.domain.usecases.cloud.DownloadState
import org.cryptomator.generator.Callback
import org.cryptomator.generator.InstanceState
import org.cryptomator.generator.Unsubscribable
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.ImagePreviewFile
import org.cryptomator.presentation.model.ImagePreviewFilesStore
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.model.mappers.CloudFileModelMapper
import org.cryptomator.presentation.ui.activity.view.ImagePreviewView
import org.cryptomator.presentation.ui.dialog.ConfirmDeleteCloudNodeDialog
import org.cryptomator.presentation.util.ContentResolverUtil
import org.cryptomator.presentation.util.FileUtil
import org.cryptomator.presentation.util.OpenOnFirstWrite
import org.cryptomator.presentation.util.ShareFileHelper
import org.cryptomator.presentation.workflow.ActivityResult
import org.cryptomator.util.ExceptionUtil
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import timber.log.Timber

@PerView
class ImagePreviewPresenter @Inject constructor( //
	exceptionMappings: ExceptionHandlers,  //
	private val shareFileHelper: ShareFileHelper,  //
	private val contentResolverUtil: ContentResolverUtil,  //
	private val copyDataUseCase: CopyDataUseCase,  //
	private val threadExecutor: ThreadExecutor,  //
	private val postExecutionThread: PostExecutionThread,  //
	private val cloudContentRepository: DispatchingCloudContentRepository,  //
	private val deleteNodesUseCase: DeleteNodesUseCase,  //
	private val fileUtil: FileUtil,  //
	private val cloudFileModelMapper: CloudFileModelMapper
) : Presenter<ImagePreviewView>(exceptionMappings) {

	private var isSystemUiVisible = true

	// the page downloads still running; each ended when its page goes, all when the viewer closes
	private val runningDownloads = HashSet<DownloadFilesUseCase>()

	/**
	 * The images deleted in this viewer, as indexes into its list. Saved instead of the pages, so the saved state grows
	 * with the deletions, not with the size of the folder.
	 */
	@JvmField
	@InstanceState
	var deletedImageIndexes = ArrayList<Int>()

	/** One entry per page: the index of its image in the viewer's list. */
	var pageIndexes = ArrayList<Int>()
		private set

	fun exportImageToUserSelectedLocation(uri: Uri) {
		val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
		intent.addCategory(Intent.CATEGORY_OPENABLE)
		intent.type = "*/*"
		intent.putExtra(Intent.EXTRA_TITLE, contentResolverUtil.fileName(uri))
		requestActivityResult(ActivityResultCallbacks.exportImageToUserSelectedLocation(uri.toString()), intent)
	}

	@Callback
	fun exportImageToUserSelectedLocation(result: ActivityResult, sourceUri: String?) {
		try {
			copyFile(
				contentResolverUtil.openInputStream(Uri.parse(sourceUri)),  //
				contentResolverUtil.openOutputStream(Uri.parse(result.intent()?.dataString))
			)
		} catch (e: FileNotFoundException) {
			showError(e)
		}
	}

	private fun copyFile(source: InputStream?, target: OutputStream?) {
		if (source == null || target == null) {
			throw FatalBackendException("Input- or OutputStream is null")
		}
		copyDataUseCase //
			.withSource(source) //
			.andTarget(target) //
			.run(object : DefaultResultHandler<Void?>() {
				override fun onFinished() {
					view?.showMessage(R.string.screen_file_browser_msg_file_exported)
				}
			})
	}

	fun onShareImageClicked(uri: Uri) {
		shareFileHelper.shareFile(this, uri)
	}

	fun onDeleteImageClicked(imagePreviewFile: ImagePreviewFile) {
		view?.showDialog(ConfirmDeleteCloudNodeDialog.newInstance(listOf(imagePreviewFile.cloudFileModel)))
	}

	fun onDeleteImageConfirmed(imagePreviewFile: ImagePreviewFile, index: Int) {
		view?.showProgress(ProgressModel.GENERIC)
		deleteNodesUseCase
			.withCloudNodes(listOf(imagePreviewFile.cloudFileModel.toCloudNode()))
			.run(object : DefaultResultHandler<List<CloudNode?>?>() {
				override fun onSuccess(result: List<CloudNode?>?) {
					view?.showProgress(ProgressModel.COMPLETED)
					view?.onImageDeleted(index)
				}

				override fun onError(e: Throwable) {
					Timber.tag("ImagePreviewPresenter").e(e, "Failed to delete preview image")
					view?.showProgress(ProgressModel.COMPLETED)
					showError(e)
				}
			})
	}

	/**
	 * One page per image not deleted. Deletions restored after a screen rotation stay, so images deleted in the viewer
	 * do not come back and the page count matches what the pager restores.
	 */
	fun initPageIndexes(imageCount: Int) {
		val deleted = deletedImageIndexes.toHashSet()
		pageIndexes = (0 until imageCount).filterNotTo(ArrayList()) { it in deleted }
	}

	/** Removes the page at [position] and remembers its image as deleted. */
	fun deletePage(position: Int) {
		deletedImageIndexes.add(pageIndexes.removeAt(position))
	}

	fun onImagePreviewClicked() {
		if (isSystemUiVisible) {
			view?.hideSystemUi()
		} else {
			view?.showSystemUi()
		}
		isSystemUiVisible = !isSystemUiVisible
	}

	/**
	 * The decrypted copy is opened only when the download starts writing it ([OpenOnFirstWrite]). `DownloadFiles`
	 * closes its sink only when it runs, and not every sink is run: downloads still waiting for a thread when their page
	 * goes or the viewer closes execute none. A sink that is never run must hold nothing open, and a run that fails (the
	 * vault was locked meanwhile) must not create the copy after the lock's cleanup. Nor may the success handler, which
	 * can run after that cleanup too: it creates the copy only for a download known to be empty.
	 *
	 * Workaround: every page download gets its own use case, created here from the dependencies the injected one would
	 * have. One instance per screen is what injection gives, and a generated use case keeps the parameters of its latest
	 * run in one field that its background thread reads only when the run starts. Downloads that overlap (the pages next
	 * to the visible one, the three pages built again after a deletion, downloads waiting for a busy thread) would then
	 * all download the latest page, and the earlier pages would be given that page's copy: a page would show another
	 * image under its own name. The workaround can be removed, and the injected use case used again, once the generated
	 * use-case template runs each request on its own.
	 *
	 * Returns what ends this download, for the page to call when it no longer needs it: a download still waiting for a
	 * thread then never runs, so it does not hold up the visible page; one already running is not stopped, but its
	 * result reaches no page. Calling it after the download finished does nothing.
	 */
	fun onMissingImagePreviewFile(imagePreviewFile: ImagePreviewFile): Unsubscribable {
		val cloudFileModel = imagePreviewFile.cloudFileModel
		val downloadFile = DownloadFile.Builder() //
			.setDownloadFile(cloudFileModel.toCloudNode()) //
			.setDataSink(OpenOnFirstWrite { fileUtil.newDecryptedData(cloudFileModel) }) //
			.build()
		val download = DownloadFilesUseCase(threadExecutor, postExecutionThread, cloudContentRepository)
		runningDownloads.add(download)
		download //
			.withDownloadFiles(listOf(downloadFile)) //
			.run(object : DefaultProgressAwareResultHandler<List<CloudFile>, DownloadState>() {
				override fun onSuccess(result: List<CloudFile>) {
					val downloaded = cloudFileModelMapper.toModel(result[0])
					val copy = fileUtil.fileFor(downloaded)
					if (!copy.exists()) {
						// a downloaded empty file wrote nothing, so its copy is created here. A copy missing for any other
						// reason was removed after the download (the cleanup when the vault is locked, the system clearing
						// the cache), or the listed size was unknown or out of date: nothing is created, and the page is
						// told with the URI left empty so it shows its error text instead of loading forever
						if (downloaded.size != 0L) {
							view?.showImagePreview(imagePreviewFile)
							return
						}
						copy.createNewFile()
					}
					imagePreviewFile.uri = fileUtil.contentUriFor(downloaded)
					view?.showImagePreview(imagePreviewFile)
				}

				override fun onError(e: Throwable) {
					if (ExceptionUtil.contains(e, IOException::class.java, ExceptionUtil.thatContainsMessage("Stream Closed"))) {
						// ignore error
						Timber.tag("ImagePreviewPresenter").d("User swiped to quickly and close the stream before finishing the download.")
					} else {
						super.onError(e)
						// the page is told with the URI left empty, as for a missing copy, so it shows its error text
						// instead of loading forever. Not for a vault locked meanwhile: the lock closes the viewer with
						// its pages. A download ended on purpose (page left, viewer closed) reports nothing here at all
						if (!ExceptionUtil.contains(e, MissingCryptorException::class.java)) {
							view?.showImagePreview(imagePreviewFile)
						}
					}
				}

				override fun onFinished() {
					runningDownloads.remove(download)
				}
			})
		return Unsubscribable {
			if (runningDownloads.remove(download)) {
				download.unsubscribe()
			}
		}
	}

	/**
	 * The URI that Share and Export act on: the copy of [namedFile], the file the title names, as a page of [pageFiles]
	 * has it. Pages restored after the viewer was recreated hold their own copy of their file, with the URI they were
	 * saved with or got from their own download, while the rebuilt list has a URI only for the opened image. Null while
	 * no page has a copy of that file (still downloading, or the download left none); another file's page never counts.
	 */
	fun shownImageUri(namedFile: CloudFileModel, pageFiles: List<ImagePreviewFile?>): Uri? {
		return pageFiles.filter { it?.cloudFileModel == namedFile }.firstNotNullOfOrNull { it?.uri }
	}

	fun getImagePreviewFiles(imagePreviewFileStore: ImagePreviewFilesStore, index: Int): ArrayList<ImagePreviewFile> {
		val imagePreviewFiles = imagePreviewFileStore.cloudFileModels.mapTo(ArrayList<ImagePreviewFile>()) { ImagePreviewFile(it, null) }

		// first file is already downloaded
		val cloudFileModel = imagePreviewFileStore.cloudFileModels[index]
		imagePreviewFiles[index] = ImagePreviewFile(cloudFileModel, fileUtil.contentUriFor(cloudFileModel))
		return imagePreviewFiles
	}

	init {
		unsubscribeOnDestroy(copyDataUseCase, deleteNodesUseCase, Unsubscribable {
			runningDownloads.forEach { it.unsubscribe() }
			runningDownloads.clear()
		})
	}
}
