package org.cryptomator.presentation.presenter

import android.net.Uri
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.usecases.cloud.UploadFilesUseCase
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
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.File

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
}
