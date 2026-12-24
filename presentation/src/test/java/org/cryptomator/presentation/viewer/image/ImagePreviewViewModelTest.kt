package org.cryptomator.presentation.viewer.image

import android.net.Uri
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.cryptomator.data.repository.DispatchingCloudContentRepository
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.exception.NetworkConnectionException
import org.cryptomator.domain.usecases.CopyDataUseCase
import org.cryptomator.domain.usecases.cloud.DeleteNodesUseCase
import org.cryptomator.domain.usecases.cloud.DownloadFilesUseCase
import org.cryptomator.presentation.R
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.ImagePreviewFilesStore
import org.cryptomator.presentation.screen.OperationRunner
import org.cryptomator.presentation.screen.ScreenArguments
import org.cryptomator.presentation.util.ContentResolverUtil
import org.cryptomator.presentation.util.FileIcon
import org.cryptomator.presentation.util.FileUtil
import org.cryptomator.presentation.util.VaultLockWatcher
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.AdditionalAnswers
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executor

@OptIn(ExperimentalCoroutinesApi::class)
class ImagePreviewViewModelTest {

	@TempDir
	lateinit var decryptedFolder: File

	// the use-case threads: runs wait here until the test lets them start, like runs waiting for a busy thread
	private val waitingRuns = ArrayDeque<Runnable>()

	private val files = listOf("first.png", "opened.png", "third.png").map { fileNamed(it) }
	private val uris = files.associateWith { mock<Uri>() }
	private val repository = mock<DispatchingCloudContentRepository> {
		on { read(any(), anyOrNull(), any(), any()) } doAnswer { it.getArgument<OutputStream>(2).write(1) }
	}
	private val fileUtil = mock<FileUtil> {
		on { fileFor(any()) } doAnswer { copyOf(it.getArgument(0)) }
		on { newDecryptedData(any()) } doAnswer { copyOf(it.getArgument(0)).outputStream() }
		on { contentUriFor(any()) } doAnswer { uris[it.getArgument(0)] ?: mock() }
	}
	private val contentResolverUtil = mock<ContentResolverUtil>()
	private val vaultLockWatcher = mock<VaultLockWatcher>()
	private val screenArguments = ScreenArguments(mock())

	@BeforeEach
	fun setup() = Dispatchers.setMain(UnconfinedTestDispatcher())

	@AfterEach
	fun tearDown() = Dispatchers.resetMain()

	@Test
	fun `downloads that wait together each give their page its own image`() {
		val inTest = viewer()

		inTest.download(0)
		inTest.download(2)
		startWaitingRuns()

		assertEquals(files.map { uris[it] }, (0..2).map { inTest.uriOf(it) })
	}

	@Test
	fun `a page that is left ends its own waiting download alone and starts a new one when it is built again`() {
		val inTest = viewer()

		inTest.download(0)
		inTest.download(2)
		inTest.pageLeft(0)
		startWaitingRuns()
		verify(repository, times(1)).read(any(), anyOrNull(), any(), any())
		assertEquals(uris[files[2]], inTest.uriOf(2))

		inTest.download(0)
		inTest.download(0)
		startWaitingRuns()
		verify(repository, times(2)).read(any(), anyOrNull(), any(), any())
		assertEquals(uris[files[0]], inTest.uriOf(0))

		inTest.pageLeft(0)
		assertEquals(uris[files[0]], inTest.uriOf(0))
	}

	@Test
	fun `a failed download is reported once, still shown on a re-created page and tried again when its page was left and is built again`() {
		val inTest = viewer()
		whenever(repository.read(any(), anyOrNull(), any(), any())).doAnswer {
			it.getArgument<OutputStream>(2).write(1)
			throw NetworkConnectionException()
		}

		inTest.download(0)
		startWaitingRuns()

		assertFalse(copyOf(files[0]).exists())
		assertEquals(DecryptedCopy.Unavailable, inTest.copyOf(0))
		assertTrue(inTest.state.value.error is NetworkConnectionException)
		inTest.errorShown()
		assertNull(inTest.state.value.error)

		inTest.download(0)
		assertEquals(DecryptedCopy.Unavailable, inTest.copyOf(0))

		inTest.pageLeft(0)
		inTest.download(0)
		assertEquals(DecryptedCopy.Downloading, inTest.copyOf(0))
	}

	@Test
	fun `the answer on a heavy image stays with it and its copy, also after a deletion moved the pages up`() {
		val inTest = viewer()

		inTest.keepHeavyChoice(2, HeavyChoice.COMPRESSED)
		inTest.pageLeft(2)
		inTest.deleteImage(0)
		inTest.deletedImageRemoved()
		inTest.keepHeavyChoice(1, HeavyChoice.ORIGINAL)

		assertEquals(listOf(HeavyChoice.ORIGINAL, HeavyChoice.COMPRESSED), inTest.state.value.images.map { it.heavyChoice })
		assertEquals(uris[files[1]], inTest.uriOf(1))
	}

	@Test
	fun `hidden controls stay hidden until the next tap, also while a lock closes the viewer`() {
		val inTest = viewer()
		repeat(2) { inTest.toggleControls() }
		assertFalse(inTest.state.value.controlsHidden)

		inTest.toggleControls()
		inTest.onVaultLocked()

		assertEquals(ImagePreviewState(controlsHidden = true, closedByLock = true), inTest.state.value)
	}

	@Test
	fun `an empty image gets its copy, any other image without one is unavailable`() {
		val inTest = viewer(listOf(fileNamed("empty.png", 0L), files[1], files[2]))
		whenever(repository.read(any(), anyOrNull(), any(), any())).doAnswer { }

		inTest.download(0)
		inTest.download(2)
		startWaitingRuns()

		assertTrue(File(decryptedFolder, "empty.png").exists())
		assertTrue(inTest.copyOf(0) is DecryptedCopy.Available)
		assertEquals(DecryptedCopy.Unavailable, inTest.copyOf(2))
	}

	@Test
	fun `a deleted image keeps its place until the screen has removed its page`() {
		val inTest = viewer()
		assertEquals(1, inTest.firstPage())
		inTest.askBeforeDeleting(1)
		inTest.askBeforeDeleting(2)
		assertEquals(1, inTest.state.value.askingToDelete)

		inTest.delete()
		assertNull(inTest.state.value.askingToDelete)
		assertTrue(inTest.state.value.deleting)
		startWaitingRuns()

		verify(repository).delete(files[1].toCloudNode())
		assertFalse(inTest.state.value.deleting)
		assertEquals(1, inTest.state.value.pendingRemoval)
		assertEquals(listOf(0, 1, 2), inTest.imageIndexes())

		inTest.deletedImageRemoved()
		assertNull(inTest.state.value.pendingRemoval)
		assertEquals(listOf(0, 2), inTest.imageIndexes())
		assertEquals(1, inTest.firstPage())
	}

	@Test
	fun `the image named in the question is deleted, also after an earlier deletion moved the pages up`() {
		val inTest = viewer()
		inTest.askBeforeDeleting(1)
		inTest.deletionDeclined()
		assertNull(inTest.state.value.askingToDelete)

		listOf(0, 2).forEach { index ->
			inTest.askBeforeDeleting(index)
			inTest.delete()
			startWaitingRuns()
			inTest.deletedImageRemoved()
			verify(repository).delete(files[index].toCloudNode())
		}

		assertEquals(listOf(1), inTest.imageIndexes())
	}

	@Test
	fun `an image whose deletion failed stays and the error is reported`() {
		val inTest = viewer()
		whenever(repository.delete(any())).doThrow(NetworkConnectionException())

		inTest.askBeforeDeleting(1)
		inTest.delete()
		startWaitingRuns()

		assertEquals(ImagePreviewState(images = inTest.state.value.images, error = inTest.state.value.error), inTest.state.value)
		assertTrue(inTest.state.value.error is NetworkConnectionException)
		assertEquals(listOf(0, 1, 2), inTest.imageIndexes())
	}

	@Test
	fun `deleting the last image closes the viewer`() {
		val inTest = viewer(files.take(2).drop(1), opened = 0)

		inTest.askBeforeDeleting(0)
		inTest.delete()
		startWaitingRuns()

		assertTrue(inTest.state.value.allDeleted)
	}

	@Test
	fun `a lock leaves nothing of the images, also of a download that is creating its copy`() {
		val inTest = viewer()
		copyOf(files[1]).createNewFile()
		whenever(fileUtil.newDecryptedData(any())).doAnswer {
			inTest.onVaultLocked()
			copyOf(it.getArgument(0)).outputStream()
		}

		inTest.askBeforeDeleting(1)
		inTest.download(0)
		startWaitingRuns()
		inTest.askBeforeDeleting(0)

		assertEquals(ImagePreviewState(closedByLock = true), inTest.state.value)
		assertEquals(emptyList<File>(), decryptedFolder.listFiles()?.toList())
	}

	@Test
	fun `closing the viewer ends every waiting download and drops its list`() {
		val key = listKey()
		val inTest = viewModel(key).also { it.download(0) }

		inTest.destroy()
		inTest.viewerFinished()
		startWaitingRuns()

		verify(vaultLockWatcher).stop()
		verifyNoInteractions(repository)
		assertNull(screenArguments.get(key))
	}

	@Test
	fun `a viewer without its list, or with its vault locked, closes at once`() {
		assertTrue(viewModel("unknown key").state.value.closedByLock)

		whenever(vaultLockWatcher.isVaultLocked(files[1])).thenReturn(true)
		assertEquals(ImagePreviewState(closedByLock = true), viewer().state.value)
	}

	@Test
	fun `an export is reported as done only if it succeeded and only when its target was asked for`() {
		val inTest = viewer()
		val target = mock<Uri>()
		val exported = ByteArrayOutputStream()
		whenever(contentResolverUtil.openInputStream(uris.getValue(files[1]))).thenAnswer { ByteArrayInputStream(byteArrayOf(7)) }
		whenever(contentResolverUtil.openOutputStream(target)).thenReturn(exported).thenAnswer { throw IOException("no space left") }

		inTest.onExportTargetChosen(target)
		assertTrue(waitingRuns.isEmpty())

		inTest.export(1)
		assertEquals(1, inTest.state.value.exportRequest)
		inTest.exportRequestLaunched()
		inTest.onExportTargetChosen(target)
		startWaitingRuns()
		assertEquals(listOf<Byte>(7), exported.toByteArray().toList())
		assertEquals(R.string.screen_file_browser_msg_file_exported, inTest.state.value.message)
		inTest.messageShown()

		inTest.export(1)
		inTest.exportRequestLaunched()
		inTest.onExportTargetChosen(target)
		startWaitingRuns()
		assertNull(inTest.state.value.message)
		assertEquals("no space left", inTest.state.value.error?.message)
	}

	@Test
	fun `a lock stops an export that is already copying`() {
		val inTest = viewer()
		val source = mock<InputStream>(defaultAnswer = AdditionalAnswers.delegatesTo(ByteArrayInputStream(LARGE_IMAGE)))

		val exported = inTest.exportInterruptedBy(source) { inTest.onVaultLocked() }

		assertTrue(exported.size() in 1 until LARGE_IMAGE.size)
		assertEquals(ImagePreviewState(closedByLock = true), inTest.state.value)
		verify(source).close()
		verify(exported).close()
	}

	@Test
	fun `an export that is already copying is completed when the viewer is closed without a lock`() {
		val inTest = viewer()

		val exported = inTest.exportInterruptedBy(ByteArrayInputStream(LARGE_IMAGE)) {
			inTest.destroy()
			inTest.viewerFinished()
		}

		assertEquals(LARGE_IMAGE.size, exported.size())
	}

	@Test
	fun `an export awaited when Android destroyed the viewer is completed once by the viewer created again`() {
		val key = listKey()
		val target = mock<Uri>()
		val exported = ByteArrayOutputStream()
		whenever(contentResolverUtil.openInputStream(uris.getValue(files[2]))).thenAnswer { ByteArrayInputStream(byteArrayOf(7)) }
		whenever(contentResolverUtil.openOutputStream(target)).thenReturn(exported)
		viewModel(key).awaitExportOfThird().destroy()

		val inTest = viewModel(key)
		inTest.download(2)
		assertTrue(waitingRuns.isEmpty())
		repeat(2) { inTest.onExportTargetChosen(target) }
		startWaitingRuns()

		assertEquals(listOf<Byte>(7), exported.toByteArray().toList())
		verify(contentResolverUtil, times(1)).openOutputStream(target)
		assertEquals(R.string.screen_file_browser_msg_file_exported, inTest.state.value.message)
	}

	@Test
	fun `images deleted before Android destroyed the viewer stay gone, also one whose page was still to be removed`() {
		val key = listKey()
		val destroyed = viewModel(key)
		destroyed.deleteImage(1)
		destroyed.deletedImageRemoved()
		destroyed.deleteImage(0)
		destroyed.destroy()

		val inTest = viewModel(key)
		assertEquals(listOf(0, 2), inTest.imageIndexes())
		assertEquals(0, inTest.state.value.pendingRemoval)

		inTest.deletedImageRemoved()
		inTest.destroy()
		assertEquals(listOf(2), viewModel(key).imageIndexes())
	}

	@Test
	fun `a lock while the viewer is destroyed closes it on return and drops its export`() {
		val key = listKey()
		viewModel(key).awaitExportOfThird().destroy()
		screenArguments.remove(key)

		val inTest = viewModel(key)
		inTest.onExportTargetChosen(mock())
		startWaitingRuns()

		assertEquals(ImagePreviewState(closedByLock = true), inTest.state.value)
		verifyNoInteractions(contentResolverUtil)
	}

	private fun viewer(files: List<CloudFileModel> = this.files, opened: Int = 1): ImagePreviewViewModel = viewModel(listKey(files, opened))

	private fun listKey(files: List<CloudFileModel> = this.files, opened: Int = 1): String {
		copyOf(files[opened]).createNewFile()
		return screenArguments.put(ImagePreviewFilesStore(files, opened), vault = null)
	}

	/** [interrupt] comes while the first block is being written. */
	private fun ImagePreviewViewModel.exportInterruptedBy(source: InputStream, interrupt: () -> Unit): ByteArrayOutputStream {
		val target = mock<Uri>()
		val exported = spy(object : ByteArrayOutputStream() {
			override fun write(b: ByteArray, off: Int, len: Int) {
				if (size() == 0) {
					interrupt()
				}
				super.write(b, off, len)
			}
		})
		whenever(contentResolverUtil.openInputStream(uris.getValue(files[1]))).thenReturn(source)
		whenever(contentResolverUtil.openOutputStream(target)).thenReturn(exported)
		export(1)
		exportRequestLaunched()
		onExportTargetChosen(target)
		startWaitingRuns()
		return exported
	}

	private fun ImagePreviewViewModel.awaitExportOfThird() = apply {
		download(2)
		startWaitingRuns()
		export(2)
		exportRequestLaunched()
	}

	private fun ImagePreviewViewModel.deleteImage(index: Int) {
		askBeforeDeleting(index)
		delete()
		startWaitingRuns()
	}

	private fun ImagePreviewViewModel.destroy() = ViewModelStore().also { it.put("viewer", this) }.clear()

	private fun viewModel(imageListKey: String): ImagePreviewViewModel {
		val operations = OperationRunner(Executor { waitingRuns += it }, Dispatchers.Unconfined)
		return ImagePreviewViewModel(
			imageListKey, screenArguments, DownloadFilesUseCase(mock(), mock(), repository), DeleteNodesUseCase(mock(), mock(), repository),
			CopyDataUseCase(mock(), mock()), fileUtil, contentResolverUtil, vaultLockWatcher, operations
		)
	}

	private fun startWaitingRuns() {
		while (waitingRuns.isNotEmpty()) {
			waitingRuns.removeFirst().run()
		}
	}

	private fun fileNamed(name: String, size: Long = 1L): CloudFileModel = CloudFileModel(mock<CloudFile> {
		on { this.name } doReturn name
		on { this.size } doReturn size
	}, FileIcon.IMAGE)

	private fun copyOf(file: CloudFileModel): File = File(decryptedFolder, file.name)

	private fun ImagePreviewViewModel.copyOf(index: Int): DecryptedCopy? = state.value.image(index)?.copy

	private fun ImagePreviewViewModel.uriOf(index: Int): Uri? = (copyOf(index) as? DecryptedCopy.Available)?.uri

	private fun ImagePreviewViewModel.imageIndexes(): List<Int> = state.value.images.map { it.index }

	private companion object {

		val LARGE_IMAGE = ByteArray(5 * 4096)
	}
}
