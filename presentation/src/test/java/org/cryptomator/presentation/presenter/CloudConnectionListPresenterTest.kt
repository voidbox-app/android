package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Context
import android.content.Intent
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.exception.CloudAlreadyExistsException
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.cloud.AddOrChangeCloudConnectionUseCase
import org.cryptomator.domain.usecases.cloud.GetCloudsUseCase
import org.cryptomator.domain.usecases.cloud.GetUsernameUseCase
import org.cryptomator.domain.usecases.cloud.RemoveCloudUseCase
import org.cryptomator.domain.usecases.vault.DeleteVaultsUseCase
import org.cryptomator.domain.usecases.vault.GetVaultListUseCase
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.CloudModel
import org.cryptomator.presentation.model.CloudTypeModel
import org.cryptomator.presentation.model.WebDavCloudModel
import org.cryptomator.presentation.model.mappers.CloudModelMapper
import org.cryptomator.presentation.ui.activity.NextcloudLoginActivity
import org.cryptomator.presentation.ui.activity.view.CloudConnectionListView
import org.cryptomator.presentation.workflow.ActivityResult
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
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

class CloudConnectionListPresenterTest {

	private val getCloudsUseCase = mock<GetCloudsUseCase>()
	private val getCloudsLauncher = mock<GetCloudsUseCase.Launcher>()
	private val getUsernameUseCase = mock<GetUsernameUseCase>()
	private val getUsernameLauncher = mock<GetUsernameUseCase.Launcher>()
	private val addOrChangeCloudConnectionUseCase = mock<AddOrChangeCloudConnectionUseCase>()
	private val addOrChangeCloudConnectionLauncher = mock<AddOrChangeCloudConnectionUseCase.Launcher>()
	private val exceptionHandlers = mock<ExceptionHandlers>()
	private val cloudModelMapper = mock<CloudModelMapper>()
	private val view = mock<CloudConnectionListView>()

	private val nextcloudConnection = WebDavCloud.aWebDavCloudCloud().withId(7L).withUrl("https://cloud.example.com/remote.php/dav/files/alice").withUsername("alice").withPassword("encrypted").build()
	private val webDavConnection = WebDavCloud.aWebDavCloudCloud().withId(8L).withUrl("https://dav.example.com/dav").withUsername("bob").withPassword("encrypted").build()

	private lateinit var inTest: CloudConnectionListPresenter

	@BeforeEach
	fun setup() {
		whenever(getCloudsUseCase.withCloudType(any())).thenReturn(getCloudsLauncher)
		whenever(getUsernameUseCase.withCloud(any())).thenReturn(getUsernameLauncher)
		whenever(addOrChangeCloudConnectionUseCase.withCloud(any())).thenReturn(addOrChangeCloudConnectionLauncher)
		inTest = CloudConnectionListPresenter(
			getCloudsUseCase,
			getUsernameUseCase,
			mock<RemoveCloudUseCase>(),
			addOrChangeCloudConnectionUseCase,
			mock<GetVaultListUseCase>(),
			mock<DeleteVaultsUseCase>(),
			cloudModelMapper,
			exceptionHandlers
		)
		inTest.view = view
	}

	@Test
	fun testNextcloudListShowsOnlyNextcloudConnections() {
		inTest.setSelectedCloudType(CloudTypeModel.NEXTCLOUD)

		assertThat(shownConnections(listOf(nextcloudConnection, webDavConnection)), `is`(listOf<Cloud>(nextcloudConnection)))
	}

	@Test
	fun testWebDavListStillShowsAllWebDavConnections() {
		inTest.setSelectedCloudType(CloudTypeModel.WEBDAV)

		assertThat(shownConnections(listOf(nextcloudConnection, webDavConnection)), `is`(listOf<Cloud>(nextcloudConnection, webDavConnection)))
	}

	@Test
	fun testAddInNextcloudListStartsTheSignIn() {
		val activity = mock<Activity>()
		whenever(view.activity()).thenReturn(activity)
		whenever(view.context()).thenReturn(mock<Context>())
		inTest.setSelectedCloudType(CloudTypeModel.NEXTCLOUD)
		val targets = mutableListOf<Any?>()
		Mockito.mockConstruction(Intent::class.java) { _, context -> targets.add(context.arguments().getOrNull(1)) }.use { intents ->
			inTest.onAddConnectionClicked()

			assertThat(targets, `is`(listOf<Any?>(NextcloudLoginActivity::class.java)))
			verify(activity).startActivityForResult(eq(intents.constructed().single()), any())
		}
	}

	@Test
	fun testFinishedSignInReloadsTheList() {
		inTest.setSelectedCloudType(CloudTypeModel.NEXTCLOUD)

		inTest.nextcloudLoginFinished(ActivityResult(mock(), mock<Intent>(), true))

		verify(getCloudsUseCase).withCloudType(CloudType.WEBDAV)
		verify(exceptionHandlers, never()).handle(any(), any())
	}

	@Test
	fun testAlreadyStoredConnectionMessageIsShownInTheList() {
		inTest.setSelectedCloudType(CloudTypeModel.NEXTCLOUD)
		val error = CloudAlreadyExistsException()
		val intent = mock<Intent>()
		whenever(intent.getSerializableExtra(NextcloudLoginPresenter.LOGIN_ERROR)).thenReturn(error)

		inTest.nextcloudLoginFinished(ActivityResult(mock(), intent, false))

		verify(getCloudsUseCase).withCloudType(CloudType.WEBDAV)
		verify(exceptionHandlers).handle(view, error)
	}

	@Test
	fun testCancelledSignInOnlyReloadsTheList() {
		inTest.setSelectedCloudType(CloudTypeModel.NEXTCLOUD)

		inTest.nextcloudLoginFinished(ActivityResult(mock(), null, false))

		verify(getCloudsUseCase).withCloudType(CloudType.WEBDAV)
		verify(exceptionHandlers, never()).handle(any(), any())
	}

	private fun shownConnections(stored: List<Cloud>): List<Cloud> {
		whenever(cloudModelMapper.toModel(any())).thenAnswer { WebDavCloudModel(it.getArgument(0)) }
		inTest.loadCloudList()

		verify(getCloudsUseCase).withCloudType(CloudType.WEBDAV)
		val cloudsHandler = argumentCaptor<ResultHandler<List<Cloud>>>()
		verify(getCloudsLauncher).run(cloudsHandler.capture())
		cloudsHandler.firstValue.onSuccess(stored)
		val shown = argumentCaptor<List<CloudModel>>()
		verify(view).showCloudModels(shown.capture())
		return shown.firstValue.map { it.toCloud() }
	}
}
