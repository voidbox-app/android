package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.cryptomator.data.cloud.crypto.CryptoCloud
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.CloudNode
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.Vault
import org.cryptomator.domain.usecases.GetDecryptedCloudForVaultUseCase
import org.cryptomator.domain.usecases.ProgressAwareResultHandler
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.cloud.FailedUpload
import org.cryptomator.domain.usecases.cloud.GetCloudListUseCase
import org.cryptomator.domain.usecases.cloud.GetRootFolderUseCase
import org.cryptomator.domain.usecases.cloud.UploadFailure
import org.cryptomator.domain.usecases.cloud.UploadFilesUseCase
import org.cryptomator.domain.usecases.cloud.UploadResult
import org.cryptomator.domain.usecases.cloud.UploadState
import org.cryptomator.domain.usecases.vault.GetUnverifiedVaultConfigUseCase
import org.cryptomator.domain.usecases.vault.GetVaultListUseCase
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.CloudFolderModel
import org.cryptomator.presentation.model.UploadResultModel
import org.cryptomator.presentation.model.VaultModel
import org.cryptomator.presentation.model.mappers.CloudFolderModelMapper
import org.cryptomator.presentation.model.mappers.ProgressModelMapper
import org.cryptomator.presentation.model.mappers.UploadResultModelMapper
import org.cryptomator.presentation.ui.activity.BrowseFilesActivity
import org.cryptomator.presentation.ui.activity.view.SharedFilesView
import org.cryptomator.presentation.util.ContentResolverUtil
import org.cryptomator.presentation.workflow.ActivityResult
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import org.cryptomator.util.file.FileCacheUtils
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.`is`
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class SharedFilesPresenterTest {

	private val vault = Vault.aVault() //
		.withId(2L) //
		.withPosition(2) //
		.withName("Work") //
		.withPath("/work") //
		.withCloudType(CloudType.WEBDAV) //
		.build()
	private val vaultModel = VaultModel(vault)

	private val getRootFolderUseCase = mock<GetRootFolderUseCase>()
	private val getRootFolderLauncher = mock<GetRootFolderUseCase.Launcher>()
	private val getCloudListUseCase = mock<GetCloudListUseCase>()
	private val getCloudListLauncher = mock<GetCloudListUseCase.Launcher>()
	private val getUnverifiedVaultConfigUseCase = mock<GetUnverifiedVaultConfigUseCase>()
	private val cloudFolderModelMapper = mock<CloudFolderModelMapper>()
	private val uploadFilesUseCase = mock<UploadFilesUseCase>()
	private val uploadLauncher = mock<UploadFilesUseCase.Launcher>()
	private val contentResolverUtil = mock<ContentResolverUtil>()
	private val uploadResultModelMapper = mock<UploadResultModelMapper>()
	private val uploadResultModel = mock<UploadResultModel>()
	private val sharedFile = mock<Uri>()
	private val activity = mock<Activity>()
	private val context = mock<Context>()
	private val view = mock<SharedFilesView>()

	private val unlockedCloud = mock<CryptoCloud>()
	private val root = mock<CloudFolder>()
	private val rootModel = mock<CloudFolderModel>()

	@BeforeEach
	fun setup() {
		whenever(view.activity()).thenReturn(activity)
		whenever(view.context()).thenReturn(context)
		whenever(context.getString(any())).thenReturn("text")
		whenever(getUnverifiedVaultConfigUseCase.withVault(any())).thenReturn(mock())
		whenever(getRootFolderUseCase.withCloud(unlockedCloud)).thenReturn(getRootFolderLauncher)
		whenever(getCloudListUseCase.withFolder(root)).thenReturn(getCloudListLauncher)
		whenever(root.cloud).thenReturn(unlockedCloud)
		whenever(unlockedCloud.vault).thenReturn(vault)
		whenever(cloudFolderModelMapper.toModel(root)).thenReturn(rootModel)
		whenever(uploadFilesUseCase.withParent(root)).thenReturn(uploadLauncher)
		whenever(uploadLauncher.andFiles(any())).thenReturn(uploadLauncher)
		whenever(contentResolverUtil.fileName(sharedFile)).thenReturn("IMG_1.jpg")
		whenever(uploadResultModelMapper.toModel(any(), any(), any())).thenReturn(uploadResultModel)
	}

	@Test
	fun testSaveStartedBeforeRecreationGoesOnAfterTheUnlock() {
		val screen = presenter()
		screen.onVaultSelected(vaultModel)
		screen.onSaveButtonPressed(emptyList())
		verify(view).showSaveWait(true)

		val recreated = recreated(screen)
		// a re-created share screen reads the shared files from its intent again
		recreated.onFilesShared(listOf(sharedFile))
		recreated.vaultUnlockedSharedFiles(unlocked())
		rootFolderLoaded()
		val existingNames = argumentCaptor<ResultHandler<List<CloudNode>>>()
		verify(getCloudListLauncher).run(existingNames.capture())
		existingNames.firstValue.onSuccess(emptyList())

		val upload = argumentCaptor<ProgressAwareResultHandler<UploadResult, UploadState>>()
		verify(uploadLauncher).run(upload.capture())
		upload.firstValue.onSuccess(UploadResult(emptyList(), listOf(FailedUpload("IMG_1.jpg", UploadFailure(UploadFailure.Kind.SERVER_REFUSED, 403)))))
		upload.firstValue.onFinished()

		verify(view).showUploadResult(uploadResultModel)
		verify(view, never()).finish()
		verify(activity, never()).startActivityForResult(any(), any())
	}

	@Test
	fun testFolderChoiceStartedBeforeRecreationOpensTheChooserAfterTheUnlock() {
		val screen = presenter()
		screen.onVaultSelected(vaultModel)
		screen.onChooseLocationPressed()
		verify(view).showChooseLocationWait(true)

		val recreated = recreated(screen)
		val targets = mutableListOf<Any?>()
		Mockito.mockConstruction(Intent::class.java) { _, construction -> targets.add(construction.arguments().getOrNull(1)) }.use { intents ->
			recreated.vaultUnlockedSharedFiles(unlocked())
			rootFolderLoaded()

			assertThat(targets, `is`(listOf<Any?>(BrowseFilesActivity::class.java)))
			val intent = intents.constructed().single()
			verify(intent).putExtra("title", "Work")
			verify(activity).startActivityForResult(eq(intent), any())
		}
		verify(getCloudListLauncher, never()).run(any<ResultHandler<List<CloudNode>>>())
	}

	private fun presenter(): SharedFilesPresenter {
		val presenter = SharedFilesPresenter(
			mock<GetVaultListUseCase>(),
			getRootFolderUseCase,
			mock<GetDecryptedCloudForVaultUseCase>(),
			uploadFilesUseCase,
			getCloudListUseCase,
			contentResolverUtil,
			mock<FileCacheUtils>(),
			mock<AuthenticationExceptionHandler>(),
			cloudFolderModelMapper,
			mock<ProgressModelMapper>(),
			uploadResultModelMapper,
			UnlockWait(getUnverifiedVaultConfigUseCase, mock()),
			mock<ExceptionHandlers>()
		)
		presenter.view = view
		return presenter
	}

	/** A new presenter with the old one's saved state, as after a theme change or a process killed behind the unlock screen. */
	private fun recreated(old: SharedFilesPresenter): SharedFilesPresenter {
		val state = savedState()
		InstanceStates.save(old, state)
		old.destroy()
		val presenter = presenter()
		InstanceStates.restore(presenter, state)
		return presenter
	}

	private fun unlocked(): ActivityResult {
		val intent = mock<Intent>()
		whenever(intent.getSerializableExtra(Presenter.SINGLE_RESULT)).thenReturn(unlockedCloud as Cloud)
		val result = mock<ActivityResult>()
		whenever(result.intent()).thenReturn(intent)
		return result
	}

	private fun rootFolderLoaded() {
		val handler = argumentCaptor<ResultHandler<CloudFolder>>()
		verify(getRootFolderLauncher).run(handler.capture())
		handler.firstValue.onSuccess(root)
	}
}
