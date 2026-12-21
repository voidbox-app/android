package org.cryptomator.presentation.presenter

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.usecases.cloud.FailedUpload
import org.cryptomator.domain.usecases.cloud.Progress
import org.cryptomator.domain.usecases.cloud.UploadFailure
import org.cryptomator.domain.usecases.cloud.UploadFile
import org.cryptomator.domain.usecases.cloud.UploadFilesUseCase
import org.cryptomator.domain.usecases.cloud.UploadResult
import org.cryptomator.domain.usecases.cloud.UploadState
import org.cryptomator.domain.usecases.ProgressAwareResultHandler
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.CloudFolderModel
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.model.UploadResultModel
import org.cryptomator.presentation.model.mappers.CloudFileModelMapper
import org.cryptomator.presentation.model.mappers.UploadResultModelMapper
import org.cryptomator.presentation.ui.activity.view.BrowseFilesView
import org.cryptomator.presentation.util.ContentResolverUtil
import org.cryptomator.presentation.workflow.ActivityResult
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class BrowseFilesPresenterUploadTest {

	private val view: BrowseFilesView = mock()
	private val upload: UploadFilesUseCase.Launcher = mock()
	private val uploadFilesUseCase: UploadFilesUseCase = mock { on { withParent(any()) } doReturn upload }
	private val contentResolverUtil: ContentResolverUtil = mock()
	private val cloudFileModelMapper: CloudFileModelMapper = mock()
	private val uploadResultModelMapper: UploadResultModelMapper = mock()
	private val folder: CloudFolderModel = mock { on { toCloudNode() } doReturn mock() }

	private val uploadedFile: CloudFile = mock()
	private val uploadedFileModel: CloudFileModel = mock()
	private val resultModel: UploadResultModel = mock()

	private lateinit var presenter: BrowseFilesPresenter

	@BeforeEach
	fun setUp() {
		whenever(upload.andFiles(any())).thenReturn(upload)
		whenever(view.renderedCloudNodes()).thenReturn(emptyList())
		whenever(view.activity()).thenReturn(mock())
		whenever(cloudFileModelMapper.toModel(uploadedFile)).thenReturn(uploadedFileModel)
		presenter = BrowseFilesPresenter(
			mock(), mock(), mock(), mock(), uploadFilesUseCase, mock(), mock(), mock(), mock(), mock(),
			mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), contentResolverUtil, mock(),
			mock(), mock(), mock(), mock(), cloudFileModelMapper, mock(), mock(), mock(), mock(), uploadResultModelMapper,
			mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock()
		)
		presenter.view = view
	}

	@Test
	fun `when a file failed the upload dialog is not closed and shows the result, with the uploaded file in the list`() {
		val failed = listOf(FailedUpload("b.jpg", UploadFailure(UploadFailure.Kind.SERVER_REFUSED, 413)))
		whenever(uploadResultModelMapper.toModel(1, 2, failed)).thenReturn(resultModel)
		val handler = startUploadOf("a.jpg", "b.jpg")

		// the generated use case reports the overall completion right before the result
		handler.onProgress(Progress.completed())
		handler.onSuccess(UploadResult(listOf(uploadedFile), failed))
		handler.onFinished()

		verify(view, never()).showProgress(any<ProgressModel>())
		verify(view, never()).closeDialog()
		verify(view).addOrUpdateCloudNode(uploadedFileModel)
		verify(view).showUploadResult(resultModel)
	}

	@Test
	fun `when every file was uploaded the dialog is closed without a result`() {
		val handler = startUploadOf("a.jpg", "b.jpg")

		handler.onProgress(Progress.completed())
		handler.onSuccess(UploadResult(listOf(uploadedFile), emptyList()))
		handler.onFinished()

		verify(view).showProgress(eq(ProgressModel.COMPLETED))
		verify(view, never()).showUploadResult(any())
	}

	@Test
	fun `after a partial upload only the files that already exist are asked about and then replaced`() {
		val refused = FailedUpload("b.jpg", UploadFailure(UploadFailure.Kind.SERVER_REFUSED, 413))
		val existing = FailedUpload("c.jpg", UploadFailure(UploadFailure.Kind.ALREADY_EXISTS))
		whenever(uploadResultModelMapper.toModel(1, 3, listOf(refused))).thenReturn(resultModel)
		val handler = startUploadOf("a.jpg", "b.jpg", "c.jpg")
		handler.onSuccess(UploadResult(listOf(uploadedFile), listOf(refused, existing)))
		handler.onFinished()

		verify(view).showUploadResult(resultModel)
		verify(view, never()).showReplaceDialog(any(), any())

		presenter.onUploadResultClosed()

		verify(view).showReplaceDialog(listOf("c.jpg"), 1)

		presenter.uploadFilesAndReplaceExistingFiles()

		val files = argumentCaptor<List<UploadFile>>()
		verify(upload, times(2)).andFiles(files.capture())
		assertThat(files.secondValue.map { it.fileName to it.replacing }, `is`(listOf("c.jpg" to true)))
	}

	private fun startUploadOf(vararg names: String): ProgressAwareResultHandler<UploadResult, UploadState> {
		val uris = names.map { name -> mock<Uri>().also { whenever(contentResolverUtil.fileName(it)).thenReturn(name) } }
		val items = uris.map { uri -> mock<ClipData.Item> { on { getUri() } doReturn uri } }
		val clipData: ClipData = mock {
			on { itemCount } doReturn items.size
			on { getItemAt(any()) }.thenAnswer { items[it.getArgument(0)] }
		}
		val intent: Intent = mock { on { getClipData() } doReturn clipData }
		presenter.uploadLocation = folder
		presenter.selectedFiles(ActivityResult(mock(), intent, true))
		val handler = argumentCaptor<ProgressAwareResultHandler<UploadResult, UploadState>>()
		verify(upload).run(handler.capture())
		return handler.firstValue
	}
}
