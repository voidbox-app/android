package org.cryptomator.presentation.presenter

import android.net.Uri
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.usecases.ProgressAwareResultHandler
import org.cryptomator.domain.usecases.cloud.UploadFilesUseCase
import org.cryptomator.domain.usecases.cloud.UploadResult
import org.cryptomator.domain.usecases.cloud.UploadState
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.CloudFolderModel
import org.cryptomator.presentation.ui.activity.view.TextEditorView
import org.cryptomator.presentation.util.ContentResolverUtil
import org.cryptomator.presentation.util.FileUtil
import org.cryptomator.util.file.FileCacheUtils
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.File
import java.io.IOException

class TextEditorPresenterTest {

	@TempDir
	lateinit var decryptedFolder: File

	private val parentFolder = mock<CloudFolderModel> { on { toCloudNode() } doReturn mock<CloudFolder>() }
	private val textFile = mock<CloudFileModel> {
		on { name } doReturn "notes.txt"
		on { parent } doReturn parentFolder
	}
	private val saveFile = mock<Uri>()
	private val tmpFileBuilder = mock<FileCacheUtils.TmpFileBuilder>()
	private val fileCacheUtils = mock<FileCacheUtils> { on { tmpFile() } doReturn tmpFileBuilder }
	private val fileUtil = mock<FileUtil>()
	private val contentResolverUtil = mock<ContentResolverUtil>()
	private val upload = mock<UploadFilesUseCase.Launcher>()
	private val uploadFilesUseCase = mock<UploadFilesUseCase> { on { withParent(any()) } doReturn upload }
	private val view = mock<TextEditorView>()
	private lateinit var decryptedCopy: File

	private val inTest = TextEditorPresenter(fileCacheUtils, fileUtil, contentResolverUtil, uploadFilesUseCase, mock())

	@BeforeEach
	fun setUp() {
		decryptedCopy = File(decryptedFolder, "notes.txt").apply { writeText("the text") }
		whenever(fileUtil.fileFor(textFile)).thenReturn(decryptedCopy)
		whenever(tmpFileBuilder.withContent(any())).thenReturn(tmpFileBuilder)
		whenever(tmpFileBuilder.create()).thenReturn(saveFile)
		whenever(upload.andFiles(any())).thenReturn(upload)
		inTest.view = view
		inTest.setTextFile(textFile)
	}

	@Test
	fun `a lock clears the original text and the search state that are saved as instance state`() {
		inTest.existingTextFileContent.set("the text")
		inTest.query = "text"
		inTest.lastFilterLocation = 4

		inTest.discardAfterLock()

		assertEquals("", inTest.existingTextFileContent.get())
		assertNull(inTest.query)
		assertEquals(0, inTest.lastFilterLocation)
	}

	@Test
	fun `a lock deletes the decrypted copy the text was read from`() {
		inTest.discardAfterLock()

		assertFalse(decryptedCopy.exists())
	}

	@Test
	fun `after a lock the file is not read again`() {
		inTest.discardAfterLock()

		inTest.loadFileContent()

		verify(fileUtil, never()).contentUriFor(any())
		verify(contentResolverUtil, never()).openInputStream(any())
		verify(view, never()).displayTextFileContent(any())
	}

	@Test
	fun `after a lock unsaved edits are not saved`() {
		inTest.existingTextFileContent.set("the text")
		whenever(view.textFileContent).thenReturn("the text, edited")

		inTest.discardAfterLock()
		inTest.saveChanges()

		verify(fileCacheUtils, never()).tmpFile()
		verify(uploadFilesUseCase, never()).withParent(any())
	}

	@Test
	fun `a lock stops a running save and deletes the plaintext file it uploads from`() {
		inTest.existingTextFileContent.set("the text")
		whenever(view.textFileContent).thenReturn("the text, edited")
		inTest.saveChanges()
		verify(upload).run(any())

		inTest.discardAfterLock()

		verify(uploadFilesUseCase).unsubscribe()
		verify(fileCacheUtils).deleteTmpFile(saveFile)
	}

	@Test
	fun `the plaintext file a save uploads from is kept while the save runs`() {
		startSave()

		verify(fileCacheUtils, never()).deleteTmpFile(any())
	}

	@Test
	fun `the plaintext file a save uploads from is deleted once the save succeeded`() {
		val save = startSave()

		save.onSuccess(UploadResult(emptyList(), emptyList()))
		save.onFinished()

		verify(fileCacheUtils).deleteTmpFile(saveFile)
	}

	@Test
	fun `the plaintext file a save uploads from is deleted when the save failed`() {
		val save = startSave()

		save.onError(IOException())
		save.onFinished()

		verify(fileCacheUtils).deleteTmpFile(saveFile)
	}

	@Test
	fun `a lock after a finished save does not delete its plaintext file again`() {
		val save = startSave()
		save.onSuccess(UploadResult(emptyList(), emptyList()))
		save.onFinished()

		inTest.discardAfterLock()

		verify(fileCacheUtils, times(1)).deleteTmpFile(saveFile)
	}

	@Test
	fun `each of two saves deletes only its own plaintext file when it ends`() {
		val firstSave = startSave()
		val secondSaveFile = mock<Uri>()
		whenever(tmpFileBuilder.create()).thenReturn(secondSaveFile)
		val secondSave = startSave(saveCount = 2)

		firstSave.onSuccess(UploadResult(emptyList(), emptyList()))
		firstSave.onFinished()

		verify(fileCacheUtils).deleteTmpFile(saveFile)
		verify(fileCacheUtils, never()).deleteTmpFile(secondSaveFile)

		secondSave.onSuccess(UploadResult(emptyList(), emptyList()))
		secondSave.onFinished()

		verify(fileCacheUtils).deleteTmpFile(secondSaveFile)
		verify(fileCacheUtils, times(1)).deleteTmpFile(saveFile)
	}

	private fun startSave(saveCount: Int = 1): ProgressAwareResultHandler<UploadResult, UploadState> {
		inTest.existingTextFileContent.set("the text")
		whenever(view.textFileContent).thenReturn("the text, edited $saveCount")
		inTest.saveChanges()
		val handler = argumentCaptor<ProgressAwareResultHandler<UploadResult, UploadState>>()
		verify(upload, times(saveCount)).run(handler.capture())
		return handler.lastValue
	}
}
