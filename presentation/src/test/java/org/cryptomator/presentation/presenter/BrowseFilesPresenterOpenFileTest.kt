package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Intent
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.Vault
import org.cryptomator.domain.usecases.ProgressAwareResultHandler
import org.cryptomator.domain.usecases.cloud.DownloadFilesUseCase
import org.cryptomator.domain.usecases.cloud.DownloadState
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.mappers.CloudFileModelMapper
import org.cryptomator.presentation.model.mappers.ProgressStateModelMapper
import org.cryptomator.presentation.screen.ScreenArguments
import org.cryptomator.presentation.ui.activity.view.BrowseFilesView
import org.cryptomator.presentation.util.FileIcon
import org.cryptomator.presentation.util.ThumbnailCache
import org.cryptomator.util.file.MimeTypeMap
import org.cryptomator.util.file.MimeTypes
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

class BrowseFilesPresenterOpenFileTest {

	private val vault = mock<Vault>()
	private val activity = mock<Activity>()
	private val view = mock<BrowseFilesView> { on { activity() } doReturn activity }
	private val download = mock<DownloadFilesUseCase.Launcher>()
	private val downloadFiles = mock<DownloadFilesUseCase> { on { withDownloadFiles(any()) } doReturn download }
	private val mimeTypes = MimeTypes(mock<MimeTypeMap> { on { getMimeTypeFromExtension("png") } doReturn "image/png" })
	private val progressStates = mock<ProgressStateModelMapper> { on { toModel(any<DownloadState>()) } doReturn mock() }
	private val screenArguments = mock<ScreenArguments> { on { put(any(), anyOrNull()) } doReturn "key" }

	@ParameterizedTest
	@CsvSource("notes.txt, textFileKey", "photo.png, imageListKey")
	fun `the editor and the viewer are started with a key to data that belongs to the vault of the file`(name: String, extra: String) {
		val cloudFile = mock<CloudFile> { on { this.name } doReturn name }
		val file = CloudFileModel(cloudFile, FileIcon.UNKNOWN)
		val mapper = mock<CloudFileModelMapper> { on { toModel(cloudFile) } doReturn file }
		val presenter = presenter(mapper, mock { on { vaultOf(file) } doReturn vault })

		presenter.onFileClicked(file)
		val downloaded = argumentCaptor<ProgressAwareResultHandler<List<CloudFile>, DownloadState>>().apply { verify(download).run(capture()) }.firstValue
		Mockito.mockConstruction(Intent::class.java).use { intents ->
			downloaded.onSuccess(listOf(cloudFile))

			verify(screenArguments).put(any(), eq(vault))
			verify(intents.constructed().single()).putExtra(extra, "key")
			verify(activity).startActivity(intents.constructed().single())
		}
	}

	private fun presenter(mapper: CloudFileModelMapper, thumbnailCache: ThumbnailCache) = BrowseFilesPresenter(
		mock(), mock(), downloadFiles, mock(), mock(), mock(), mock(), mock(), mock(), mock(),
		mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(),
		mock(), mock(), mock(), mock(), mapper, mock(), mimeTypes, progressStates, mock(), mock(),
		mock(), mock(), mock(), thumbnailCache, mock(), mock(), mock(), screenArguments, mock()
	).also { it.view = view }
}
