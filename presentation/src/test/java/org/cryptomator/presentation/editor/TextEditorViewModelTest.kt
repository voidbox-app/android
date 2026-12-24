package org.cryptomator.presentation.editor

import android.net.Uri
import android.os.Parcelable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.usecases.CancelSignal
import org.cryptomator.domain.usecases.cloud.UploadFilesUseCase
import org.cryptomator.domain.usecases.cloud.UploadResult
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.CloudFolderModel
import org.cryptomator.presentation.screen.OperationRunner
import org.cryptomator.presentation.screen.ScreenArguments
import org.cryptomator.presentation.util.ContentResolverUtil
import org.cryptomator.presentation.util.FileUtil
import org.cryptomator.presentation.util.VaultLockWatcher
import org.cryptomator.util.file.FileCacheUtils
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Executor

@OptIn(ExperimentalCoroutinesApi::class)
class TextEditorViewModelTest {

	@TempDir
	lateinit var decryptedFolder: File

	private val scheduler = TestCoroutineScheduler()
	private val folder = mock<CloudFolderModel> { on { toCloudNode() } doReturn mock<CloudFolder>() }
	private val file = mock<CloudFileModel> {
		on { name } doReturn "notes.txt"
		on { parent } doReturn folder
	}
	private val plaintextFile = mock<Uri>()
	private val tmpFile = mock<FileCacheUtils.TmpFileBuilder> { on { withContent(any()) } doReturn it }
	private val fileCacheUtils = mock<FileCacheUtils> {
		on { tmpFile() } doReturn tmpFile
		on { read(any()) } doReturn "the text"
	}
	private val upload = mock<UploadFilesUseCase.Launcher> { on { andFiles(any()) } doReturn it }
	private val uploadFiles = mock<UploadFilesUseCase> { on { withParent(any()) } doReturn upload }
	private val fileUtil = mock<FileUtil>()
	private val contentResolverUtil = mock<ContentResolverUtil>()
	private val vaultLockWatcher = mock<VaultLockWatcher>()
	private val screenArguments = ScreenArguments(mock())
	private val fileKey = screenArguments.put(file, vault = null)

	private val decryptedCopy by lazy { File(decryptedFolder, "notes.txt").apply { createNewFile() } }

	@BeforeEach
	fun setup() {
		Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
		whenever(fileUtil.fileFor(file)).thenReturn(decryptedCopy)
		whenever(fileUtil.contentUriFor(file)).thenReturn(mock())
		whenever(contentResolverUtil.openInputStream(any())).thenReturn(mock())
		whenever(tmpFile.create()).thenReturn(plaintextFile)
	}

	@AfterEach
	fun tearDown() = Dispatchers.resetMain()

	@Test
	fun `a failed save keeps the editor open and reports the error`() {
		whenever(upload.execute(any(), any())).thenAnswer { throw IOException("no connection") }
		val inTest = editor()

		inTest.save("edited")

		assertEquals("no connection", inTest.state.value.error?.message)
		assertFalse(inTest.state.value.saving)
		assertFalse(inTest.state.value.saved)
		verify(fileCacheUtils).deleteTmpFile(plaintextFile)
	}

	@Test
	fun `a text that could not be written completely is not uploaded`() {
		whenever(tmpFile.create()).thenThrow(IOException("no space left"))
		val inTest = editor()

		inTest.save("edited")

		assertEquals("no space left", inTest.state.value.error?.message)
		assertFalse(inTest.state.value.saved)
		verify(upload, never()).execute(any(), any())
	}

	@Test
	fun `a successful save closes the editor, deletes the plaintext file and is still reported after a lock`() {
		whenever(upload.execute(any(), any())).thenReturn(UploadResult(emptyList(), emptyList()))
		val inTest = editor()

		inTest.save("edited")

		assertTrue(inTest.state.value.saved)
		assertNull(inTest.state.value.error)
		verify(tmpFile).withContent("edited")
		verify(fileCacheUtils).deleteTmpFile(plaintextFile)

		inTest.onVaultLocked()
		assertEquals(TextEditorState(saved = true, closedByLock = true), inTest.state.value)
	}

	@Test
	fun `a lock stops a running save and leaves nothing of the file`() {
		val inTest = editor()
		var stopped = false
		var deleted = false
		var deletedByLock = false
		doAnswer { deleted = true }.whenever(fileCacheUtils).deleteTmpFile(plaintextFile)
		whenever(upload.execute(any(), any())).thenAnswer {
			it.getArgument<CancelSignal>(1).onCancel { stopped = true }
			screenArguments.remove(fileKey)
			inTest.onVaultLocked()
			deletedByLock = deleted
			UploadResult(emptyList(), emptyList())
		}

		inTest.save("edited")

		assertTrue(stopped)
		assertTrue(deletedByLock)
		assertFalse(decryptedCopy.exists())
		assertNull(inTest.fileName)
		assertEquals(TextEditorState(closedByLock = true), inTest.state.value)
	}

	@Test
	fun `a lock while the file is read leaves no text`() {
		val inTest = editor(opened = false)
		whenever(contentResolverUtil.openInputStream(any())).thenAnswer {
			inTest.onVaultLocked()
			mock<InputStream>()
		}

		scheduler.advanceUntilIdle()

		assertEquals(TextEditorState(closedByLock = true), inTest.state.value)
		assertFalse(inTest.askBeforeClosing(""))
	}

	@Test
	fun `an editor created with its vault locked closes without reading the file and leaves nothing of it`() {
		whenever(vaultLockWatcher.isVaultLocked(file)).thenReturn(true)

		val inTest = editor()

		assertTrue(inTest.state.value.closedByLock)
		verify(contentResolverUtil, never()).openInputStream(any())
		assertFalse(decryptedCopy.exists())
		assertNull(screenArguments.get(fileKey))
	}

	@Test
	fun `an editor whose file is gone closes`() {
		editor().editorFinished()

		assertEquals(TextEditorState(closedByLock = true), editor().state.value)
	}

	@Test
	fun `closing asks about unsaved changes and the answer can save them`() {
		whenever(upload.execute(any(), any())).thenReturn(UploadResult(emptyList(), emptyList()))
		val inTest = editor()

		assertFalse(inTest.askBeforeClosing("the text"))
		assertTrue(inTest.askBeforeClosing("edited"))
		assertTrue(inTest.state.value.askingUnsavedChanges)

		inTest.save("edited")

		assertFalse(inTest.state.value.askingUnsavedChanges)
		assertTrue(inTest.state.value.saved)
	}

	@Test
	fun `the field's state crosses a re-creation but never replaces a text the field has not taken`() {
		val snapshot = mock<Parcelable>()
		val inTest = editor(opened = false)
		scheduler.advanceUntilIdle()

		inTest.save("")
		assertFalse(inTest.state.value.saving)
		verify(uploadFiles, never()).withParent(any())

		inTest.keepField(snapshot)
		assertEquals("the text", (inTest.state.value.pendingFieldContent as FieldContent.FileText).text)

		inTest.fieldContentTaken()
		inTest.keepField(snapshot)
		assertSame(snapshot, (inTest.state.value.pendingFieldContent as FieldContent.Snapshot).state)
	}

	private fun editor(opened: Boolean = true): TextEditorViewModel {
		val operations = OperationRunner(Executor { it.run() }, StandardTestDispatcher(scheduler))
		return TextEditorViewModel(fileKey, screenArguments, uploadFiles, fileCacheUtils, fileUtil, contentResolverUtil, vaultLockWatcher, operations).also {
			if (opened) {
				scheduler.advanceUntilIdle()
				it.fieldContentTaken()
			}
		}
	}
}
