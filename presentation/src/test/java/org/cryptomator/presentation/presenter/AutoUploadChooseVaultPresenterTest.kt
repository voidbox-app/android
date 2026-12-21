package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Context
import android.content.Intent
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.Vault
import org.cryptomator.domain.usecases.GetDecryptedCloudForVaultUseCase
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.cloud.GetRootFolderUseCase
import org.cryptomator.domain.usecases.vault.GetUnverifiedVaultConfigUseCase
import org.cryptomator.domain.usecases.vault.GetVaultListUseCase
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.CloudFolderModel
import org.cryptomator.presentation.model.VaultModel
import org.cryptomator.presentation.model.mappers.CloudFolderModelMapper
import org.cryptomator.presentation.ui.activity.BrowseFilesActivity
import org.cryptomator.presentation.ui.activity.view.AutoUploadChooseVaultView
import org.cryptomator.presentation.workflow.ActivityResult
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import org.cryptomator.util.SharedPreferencesHandler
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.`is`
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class AutoUploadChooseVaultPresenterTest {

	// not the vault saved for auto upload: only the ticked one tells which vault the chooser is for
	private val tickedVaultModel = VaultModel(
		Vault.aVault() //
			.withId(3L) //
			.withPosition(3) //
			.withName("Photos") //
			.withPath("/photos") //
			.withCloudType(CloudType.WEBDAV) //
			.build()
	)

	private val getRootFolderUseCase = mock<GetRootFolderUseCase>()
	private val getRootFolderLauncher = mock<GetRootFolderUseCase.Launcher>()
	private val getUnverifiedVaultConfigUseCase = mock<GetUnverifiedVaultConfigUseCase>()
	private val cloudFolderModelMapper = mock<CloudFolderModelMapper>()
	private val sharedPreferencesHandler = mock<SharedPreferencesHandler>()
	private val activity = mock<Activity>()
	private val context = mock<Context>()
	private val view = mock<AutoUploadChooseVaultView>()

	private val unlockedCloud = mock<Cloud>()
	private val root = mock<CloudFolder>()
	private val rootModel = mock<CloudFolderModel>()

	@BeforeEach
	fun setup() {
		whenever(view.activity()).thenReturn(activity)
		whenever(view.context()).thenReturn(context)
		whenever(context.getString(any())).thenReturn("text")
		whenever(sharedPreferencesHandler.photoUploadVault()).thenReturn(1L)
		whenever(getUnverifiedVaultConfigUseCase.withVault(any())).thenReturn(mock())
		whenever(getRootFolderUseCase.withCloud(unlockedCloud)).thenReturn(getRootFolderLauncher)
		whenever(cloudFolderModelMapper.toModel(root)).thenReturn(rootModel)
	}

	@Test
	fun testFolderChoiceStartedBeforeRecreationOpensTheChooserOfTheTickedVault() {
		val screen = presenter()
		screen.onVaultSelected(tickedVaultModel)
		screen.onChooseLocationPressed()
		verify(view).showChooseLocationWait(true)

		val state = savedState()
		InstanceStates.save(screen, state)
		screen.destroy()
		val recreated = presenter()
		InstanceStates.restore(recreated, state)

		val targets = mutableListOf<Any?>()
		Mockito.mockConstruction(Intent::class.java) { _, construction -> targets.add(construction.arguments().getOrNull(1)) }.use { intents ->
			recreated.vaultUnlockedAutoUpload(unlocked())
			val handler = argumentCaptor<ResultHandler<CloudFolder>>()
			verify(getRootFolderLauncher).run(handler.capture())
			handler.firstValue.onSuccess(root)

			assertThat(targets, `is`(listOf<Any?>(BrowseFilesActivity::class.java)))
			val intent = intents.constructed().single()
			verify(intent).putExtra("title", "Photos")
			verify(activity).startActivityForResult(eq(intent), any())
		}
	}

	private fun presenter(): AutoUploadChooseVaultPresenter {
		val presenter = AutoUploadChooseVaultPresenter(
			mock<GetVaultListUseCase>(),
			getRootFolderUseCase,
			mock<GetDecryptedCloudForVaultUseCase>(),
			cloudFolderModelMapper,
			sharedPreferencesHandler,
			mock<AuthenticationExceptionHandler>(),
			UnlockWait(getUnverifiedVaultConfigUseCase, mock()),
			mock<ExceptionHandlers>()
		)
		presenter.view = view
		return presenter
	}

	private fun unlocked(): ActivityResult {
		val intent = mock<Intent>()
		whenever(intent.getSerializableExtra(Presenter.SINGLE_RESULT)).thenReturn(unlockedCloud)
		val result = mock<ActivityResult>()
		whenever(result.intent()).thenReturn(intent)
		return result
	}
}
