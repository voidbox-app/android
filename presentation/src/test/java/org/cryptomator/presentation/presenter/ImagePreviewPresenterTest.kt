package org.cryptomator.presentation.presenter

import android.net.Uri
import io.reactivex.schedulers.Schedulers
import org.cryptomator.data.repository.DispatchingCloudContentRepository
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudNode
import org.cryptomator.domain.exception.MissingCryptorException
import org.cryptomator.domain.exception.NetworkConnectionException
import org.cryptomator.domain.executor.PostExecutionThread
import org.cryptomator.domain.executor.ThreadExecutor
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.cloud.DeleteNodesUseCase
import org.cryptomator.generator.Unsubscribable
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.ImagePreviewFile
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.model.mappers.CloudFileModelMapper
import org.cryptomator.presentation.ui.activity.view.ImagePreviewView
import org.cryptomator.presentation.util.FileIcon
import org.cryptomator.presentation.util.FileUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import java.io.File

class ImagePreviewPresenterTest {

	private val inTest = ImagePreviewPresenter(mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock())

	// the download threads: runs wait here until the test lets them start, like runs waiting for a busy thread
	private val waitingRuns = ArrayList<Runnable>()
	private val threadExecutor = ThreadExecutor { waitingRuns.add(it) }
	private val postExecutionThread = mock<PostExecutionThread> { on { scheduler }.thenReturn(Schedulers.trampoline()) }

	@Test
	fun `initPageIndexes makes one page per image on a fresh start`() {
		inTest.initPageIndexes(4)

		assertEquals(listOf(0, 1, 2, 3), inTest.pageIndexes)
	}

	@Test
	fun `deletePage removes the page and remembers its image`() {
		inTest.initPageIndexes(4)

		inTest.deletePage(1)
		inTest.deletePage(1)

		assertEquals(listOf(0, 3), inTest.pageIndexes)
		assertEquals(listOf(1, 2), inTest.deletedImageIndexes)
	}

	@Test
	fun `pages rebuilt from the saved deletions match the pages before a rotation`() {
		inTest.initPageIndexes(6)
		inTest.deletePage(4)
		inTest.deletePage(0)
		val recreated = ImagePreviewPresenter(mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock())
		recreated.deletedImageIndexes = ArrayList(inTest.deletedImageIndexes)

		recreated.initPageIndexes(6)

		assertEquals(listOf(1, 2, 3, 5), recreated.pageIndexes)
		assertEquals(inTest.pageIndexes, recreated.pageIndexes)
	}

	@Test
	fun `a successful download of an empty image ends with an existing copy`(@TempDir dir: File) {
		val copy = File(dir, "image.png")
		val model = mock<CloudFileModel> { on { size }.thenReturn(0L) }
		val fileUtil = mock<FileUtil> { on { fileFor(model) }.thenReturn(copy) }
		whenever(fileUtil.contentUriFor(model)).thenAnswer {
			check(copy.exists())
			mock<Uri>()
		}

		succeedDownload(model, fileUtil, mock())

		assertTrue(copy.exists())
		assertEquals(0L, copy.length())
	}

	/**
	 * The copy of a download listed with a size is gone, for example removed by the cleanup when the vault was locked
	 * or by the system clearing the cache. The page is told with no URI, which it shows as its error text.
	 */
	@Test
	fun `a successful download whose copy is gone creates no file and tells the page without a URI`(@TempDir dir: File) {
		val copy = File(dir, "image.png")
		val model = mock<CloudFileModel> { on { size }.thenReturn(25_000_000L) }
		val fileUtil = mock<FileUtil> { on { fileFor(model) }.thenReturn(copy) }
		val view = mock<ImagePreviewView>()
		val imagePreviewFile = ImagePreviewFile(model, null)

		succeedDownload(model, fileUtil, view, imagePreviewFile)

		assertFalse(copy.exists())
		assertNull(imagePreviewFile.uri)
		verify(fileUtil, never()).contentUriFor(any())
		verify(view).showImagePreview(imagePreviewFile)
	}

	/**
	 * Two pages ask for their downloads before either has started, as the pages next to the visible one do, the three
	 * pages built again after a deletion, or downloads waiting for a busy thread. Each page gets its own image's copy.
	 */
	@Test
	fun `downloads that wait together each give their page its own image`(@TempDir dir: File) {
		val first = downloadedImage(dir, "first.png")
		val second = downloadedImage(dir, "second.png")
		val mapper = mock<CloudFileModelMapper> {
			on { toModel(first.cloudFile) }.thenReturn(first.model)
			on { toModel(second.cloudFile) }.thenReturn(second.model)
		}
		val fileUtil = mock<FileUtil> {
			on { fileFor(first.model) }.thenReturn(first.copy)
			on { fileFor(second.model) }.thenReturn(second.copy)
			on { contentUriFor(first.model) }.thenReturn(first.uri)
			on { contentUriFor(second.model) }.thenReturn(second.uri)
		}
		val presenter = presenterWithDownloads(fileUtil, mapper)
		val firstPage = ImagePreviewFile(first.model, null)
		val secondPage = ImagePreviewFile(second.model, null)

		presenter.onMissingImagePreviewFile(firstPage)
		presenter.onMissingImagePreviewFile(secondPage)
		startWaitingRuns()

		assertEquals(first.uri, firstPage.uri)
		assertEquals(second.uri, secondPage.uri)
	}

	/** The viewer closes (for example because the vault was locked) while two page downloads still wait for a thread. */
	@Test
	fun `closing the viewer ends every waiting download`(@TempDir dir: File) {
		val first = downloadedImage(dir, "first.png")
		val second = downloadedImage(dir, "second.png")
		val repository = mock<DispatchingCloudContentRepository>()
		val presenter = presenterWithDownloads(mock(), mock(), repository)
		val firstPage = ImagePreviewFile(first.model, null)
		val secondPage = ImagePreviewFile(second.model, null)
		presenter.onMissingImagePreviewFile(firstPage)
		presenter.onMissingImagePreviewFile(secondPage)

		presenter.destroy()
		startWaitingRuns()

		verifyNoInteractions(repository)
		assertNull(firstPage.uri)
		assertNull(secondPage.uri)
	}

	/**
	 * A page is left while its download waits for a thread, then built again for the same image before that thread is
	 * free. The ended download never runs; the new page's download runs once and its image reaches the page.
	 */
	@Test
	fun `a page left and built again gets its image from its new download alone`(@TempDir dir: File) {
		val image = downloadedImage(dir, "image.png")
		val repository = mock<DispatchingCloudContentRepository>()
		val mapper = mock<CloudFileModelMapper> { on { toModel(image.cloudFile) }.thenReturn(image.model) }
		val fileUtil = mock<FileUtil> {
			on { fileFor(image.model) }.thenReturn(image.copy)
			on { contentUriFor(image.model) }.thenReturn(image.uri)
		}
		val view = mock<ImagePreviewView>()
		val presenter = presenterWithDownloads(fileUtil, mapper, repository)
		presenter.view = view
		val page = ImagePreviewFile(image.model, null)

		presenter.onMissingImagePreviewFile(page).unsubscribe()
		presenter.onMissingImagePreviewFile(page)
		startWaitingRuns()

		verify(repository, times(1)).read(any(), anyOrNull(), any(), any())
		assertEquals(image.uri, page.uri)
		verify(view, times(1)).showImagePreview(page)
	}

	/** The page goes while its download is running: the run is not stopped, but its result reaches no page. */
	@Test
	fun `a download ended while it runs gives its result to no page`(@TempDir dir: File) {
		val image = downloadedImage(dir, "image.png")
		val mapper = mock<CloudFileModelMapper> { on { toModel(image.cloudFile) }.thenReturn(image.model) }
		val fileUtil = mock<FileUtil> {
			on { fileFor(image.model) }.thenReturn(image.copy)
			on { contentUriFor(image.model) }.thenReturn(image.uri)
		}
		lateinit var endDownload: Unsubscribable
		val repository = mock<DispatchingCloudContentRepository>()
		doAnswer { endDownload.unsubscribe() }.whenever(repository).read(any(), anyOrNull(), any(), any())
		val view = mock<ImagePreviewView>()
		val presenter = presenterWithDownloads(fileUtil, mapper, repository)
		presenter.view = view
		val page = ImagePreviewFile(image.model, null)

		endDownload = presenter.onMissingImagePreviewFile(page)
		startWaitingRuns()

		verify(repository).read(any(), anyOrNull(), any(), any())
		assertNull(page.uri)
		verifyNoInteractions(view)
	}

	/** The download fails (network, server). The page is told with no URI, which it shows as its error text. */
	@Test
	fun `a failed download tells the page without a URI`(@TempDir dir: File) {
		val view = mock<ImagePreviewView>()
		val page = failDownload(dir, view) { throw NetworkConnectionException() }

		assertNull(page.uri)
		verify(view).showImagePreview(page)
	}

	/** The vault is locked while the download runs: the lock closes the viewer, no page is told. */
	@Test
	fun `a download that fails because the vault was locked tells no page`(@TempDir dir: File) {
		val view = mock<ImagePreviewView>()

		failDownload(dir, view) { throw MissingCryptorException() }

		verify(view, never()).showImagePreview(any())
	}

	/** The page goes while its download is running, and the run then fails: the failure reaches no page. */
	@Test
	fun `a download ended while it runs and then failing tells no page`(@TempDir dir: File) {
		val view = mock<ImagePreviewView>()
		lateinit var endDownload: Unsubscribable

		failDownload(dir, view, { endDownload = it }) {
			endDownload.unsubscribe()
			throw NetworkConnectionException()
		}

		verifyNoInteractions(view)
	}

	/**
	 * After a recreation the rebuilt list has no URI for a page's file, while the restored page has its own copy of that
	 * file (an equal model in another object) with the URI. Share and Export take it from that page, and never take the
	 * URI of a page that shows another file.
	 */
	@Test
	fun `shownImageUri takes the URI from the page of the named file only`() {
		val named = CloudFileModel(mock<CloudFile>(), FileIcon.IMAGE)
		val restoredCopy = CloudFileModel(named.toCloudNode(), FileIcon.IMAGE)
		val neighbour = ImagePreviewFile(CloudFileModel(mock<CloudFile>(), FileIcon.IMAGE), mock())
		val uri = mock<Uri>()

		assertEquals(uri, inTest.shownImageUri(named, listOf(neighbour, null, ImagePreviewFile(restoredCopy, uri))))
		assertNull(inTest.shownImageUri(named, listOf(neighbour, ImagePreviewFile(restoredCopy, null))))
		assertNull(inTest.shownImageUri(named, listOf(neighbour)))
	}

	/** The cloud confirms the deletion: the progress ends and the page goes. */
	@Test
	fun `an image's page goes once its deletion succeeded`() {
		val deletion = deletionOf(page = 2)
		verify(deletion.view).showProgress(ProgressModel.GENERIC)
		verify(deletion.view, never()).onImageDeleted(any())

		deletion.handler.onSuccess(listOf(mock<CloudFile>()))

		verify(deletion.view).showProgress(ProgressModel.COMPLETED)
		verify(deletion.view).onImageDeleted(2)

		deletion.handler.onFinished()

		verify(deletion.view, times(1)).showProgress(ProgressModel.COMPLETED)
		verify(deletion.view, times(1)).onImageDeleted(2)
		verifyNoInteractions(deletion.exceptionHandlers)
	}

	/** The deletion fails (no connection, no write access): the page stays, the progress ends, then the error shows. */
	@Test
	fun `an image whose deletion failed keeps its page and the error is shown`() {
		val deletion = deletionOf(page = 2)
		val failure = NetworkConnectionException()

		deletion.handler.onError(failure)
		deletion.handler.onFinished()

		val inOrder = inOrder(deletion.view, deletion.exceptionHandlers)
		inOrder.verify(deletion.view).showProgress(ProgressModel.COMPLETED)
		inOrder.verify(deletion.exceptionHandlers).handle(deletion.view, failure)
		verify(deletion.view, never()).onImageDeleted(any())
	}

	private class Deletion(val view: ImagePreviewView, val exceptionHandlers: ExceptionHandlers, val handler: ResultHandler<List<CloudNode?>?>)

	/** Confirms the deletion of the image on [page] and returns the handler its result goes to. */
	private fun deletionOf(page: Int): Deletion {
		val launcher = mock<DeleteNodesUseCase.Launcher>()
		val deleteNodesUseCase = mock<DeleteNodesUseCase> { on { withCloudNodes(any()) }.thenReturn(launcher) }
		val exceptionHandlers = mock<ExceptionHandlers>()
		val presenter = ImagePreviewPresenter(exceptionHandlers, mock(), mock(), mock(), mock(), mock(), mock(), deleteNodesUseCase, mock(), mock())
		val view = mock<ImagePreviewView>()
		presenter.view = view
		val image = mock<CloudFileModel> { on { toCloudNode() }.thenReturn(mock<CloudFile>()) }

		presenter.onDeleteImageConfirmed(ImagePreviewFile(image, null), page)

		val handler = argumentCaptor<ResultHandler<List<CloudNode?>?>>()
		verify(launcher).run(handler.capture())
		return Deletion(view, exceptionHandlers, handler.firstValue)
	}

	private class DownloadedImage(val model: CloudFileModel, val cloudFile: CloudFile, val copy: File, val uri: Uri)

	private fun downloadedImage(dir: File, name: String): DownloadedImage {
		val cloudFile = mock<CloudFile>()
		val model = mock<CloudFileModel> {
			on { toCloudNode() }.thenReturn(cloudFile)
			on { size }.thenReturn(1L)
		}
		val copy = File(dir, name).apply { writeBytes(byteArrayOf(1)) }
		return DownloadedImage(model, cloudFile, copy, mock())
	}

	private fun presenterWithDownloads(fileUtil: FileUtil, mapper: CloudFileModelMapper, repository: DispatchingCloudContentRepository = mock()): ImagePreviewPresenter {
		return ImagePreviewPresenter(mock(), mock(), mock(), mock(), threadExecutor, postExecutionThread, repository, mock(), fileUtil, mapper)
	}

	private fun startWaitingRuns() {
		while (waitingRuns.isNotEmpty()) {
			waitingRuns.removeAt(0).run()
		}
	}

	private fun succeedDownload(model: CloudFileModel, fileUtil: FileUtil, view: ImagePreviewView, imagePreviewFile: ImagePreviewFile = ImagePreviewFile(model, null)) {
		val cloudFile = mock<CloudFile>()
		whenever(model.toCloudNode()).thenReturn(cloudFile)
		val mapper = mock<CloudFileModelMapper> { on { toModel(cloudFile) }.thenReturn(model) }
		val presenter = presenterWithDownloads(fileUtil, mapper)
		presenter.view = view

		presenter.onMissingImagePreviewFile(imagePreviewFile)
		startWaitingRuns()
	}

	/** Runs one page download whose read ends in [failure]; [started] gets what ends the download. Returns the page. */
	private fun failDownload(dir: File, view: ImagePreviewView, started: (Unsubscribable) -> Unit = {}, failure: () -> Nothing): ImagePreviewFile {
		val image = downloadedImage(dir, "image.png")
		val repository = mock<DispatchingCloudContentRepository>()
		doAnswer { failure() }.whenever(repository).read(any(), anyOrNull(), any(), any())
		val presenter = presenterWithDownloads(mock(), mock(), repository)
		presenter.view = view
		val page = ImagePreviewFile(image.model, null)

		started(presenter.onMissingImagePreviewFile(page))
		startWaitingRuns()
		return page
	}
}
