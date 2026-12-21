package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.google.common.base.Optional
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.UnverifiedVaultConfig
import org.cryptomator.domain.Vault
import org.cryptomator.domain.exception.vaultconfig.UnsupportedKeyLoadingStrategyException
import org.cryptomator.domain.exception.vaultconfig.VaultConfigLoadException
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.vault.GetUnverifiedVaultConfigUseCase
import org.cryptomator.generator.BoundCallback
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.intent.UnlockVaultIntent
import org.cryptomator.presentation.model.CloudModel
import org.cryptomator.presentation.model.VaultModel
import org.cryptomator.presentation.ui.activity.view.View
import org.cryptomator.presentation.workflow.ActivityResult
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.empty
import org.hamcrest.Matchers.`is`
import org.hamcrest.Matchers.sameInstance
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import java.io.Serializable
import java.net.URI

class UnlockWaitTest {

	private val vaultModel = VaultModel(aVault(1L, "Personal"))
	private val otherVaultModel = VaultModel(aVault(2L, "Work"))
	private val config = UnverifiedVaultConfig("jwt", URI("masterkeyfile:masterkey"), 8)

	private val getUnverifiedVaultConfigUseCase = mock<GetUnverifiedVaultConfigUseCase>()
	private val launcher = mock<GetUnverifiedVaultConfigUseCase.Launcher>()
	private val authenticationExceptionHandler = mock<AuthenticationExceptionHandler>()
	private val exceptionHandlers = mock<ExceptionHandlers>()
	private val activity = mock<Activity>()
	private val context = mock<Context>()
	private val view = mock<View>()
	private val resultCallback = mock<BoundCallback<*, ActivityResult>>()
	private val authenticatedCallback = mock<BoundCallback<*, ActivityResult>>()

	private val presenter = object : Presenter<View>(exceptionHandlers) {}
	private val shownWaits = mutableListOf<VaultModel?>()
	private val signInRequests = mutableListOf<UnlockWait.Request>()

	private val inTest = UnlockWait(getUnverifiedVaultConfigUseCase, authenticationExceptionHandler)

	@BeforeEach
	fun setup() {
		whenever(view.activity()).thenReturn(activity)
		whenever(view.context()).thenReturn(context)
		whenever(getUnverifiedVaultConfigUseCase.withVault(any())).thenReturn(launcher)
		presenter.view = view
		inTest.setup(presenter, { request -> signInRequests.add(request); authenticatedCallback }) { vault -> shownWaits.add(vault) }
	}

	@Test
	fun testWaitShowsOnTheVaultUntilTheUnlockScreenOpens() {
		Mockito.mockConstruction(Intent::class.java).use { intents ->
			inTest.start(vaultModel, UnlockVaultIntent.VaultAction.UNLOCK, resultCallback)

			assertThat(shownWaits, `is`(listOf<VaultModel?>(vaultModel)))
			assertThat(inTest.isWaitingFor(vaultModel), `is`(true))
			verify(activity, never()).startActivityForResult(any(), any())

			download().onSuccess(Optional.of(config))

			assertThat(shownWaits, `is`(listOf(vaultModel, null)))
			assertThat(inTest.isWaiting, `is`(false))
			val intent = intents.constructed().single()
			verify(intent).putExtra("unverifiedVaultConfig", config as Serializable)
			verify(intent).putExtra("vaultAction", UnlockVaultIntent.VaultAction.UNLOCK as Serializable)
			verify(activity).startActivityForResult(eq(intent), any())
		}
	}

	@Test
	fun testCancelEndsTheWaitAndALateResultOpensNothing() {
		inTest.start(vaultModel, UnlockVaultIntent.VaultAction.UNLOCK, resultCallback)
		val pendingDownload = download()

		inTest.cancel()

		assertThat(shownWaits, `is`(listOf(vaultModel, null)))
		verify(getUnverifiedVaultConfigUseCase).unsubscribe()
		Mockito.mockConstruction(Intent::class.java).use { intents ->
			pendingDownload.onSuccess(Optional.of(config))

			assertThat(intents.constructed(), `is`(empty()))
		}
		verify(activity, never()).startActivityForResult(any(), any())
		verify(context, never()).startActivity(any())
		assertThat(shownWaits, `is`(listOf(vaultModel, null)))
	}

	@Test
	fun testAnotherVaultTakesOverTheWait() {
		inTest.start(vaultModel, UnlockVaultIntent.VaultAction.UNLOCK, resultCallback)
		val firstDownload = download()

		inTest.start(otherVaultModel, UnlockVaultIntent.VaultAction.UNLOCK, resultCallback)

		assertThat(shownWaits, `is`(listOf(vaultModel, null, otherVaultModel)))
		assertThat(inTest.isWaitingFor(otherVaultModel), `is`(true))
		Mockito.mockConstruction(Intent::class.java).use { intents ->
			firstDownload.onSuccess(Optional.of(config))

			assertThat(intents.constructed(), `is`(empty()))
		}
		assertThat(inTest.isWaitingFor(otherVaultModel), `is`(true))
	}

	@Test
	fun testSecondStartForTheWaitingVaultIsIgnored() {
		inTest.start(vaultModel, UnlockVaultIntent.VaultAction.UNLOCK, resultCallback)

		inTest.start(vaultModel, UnlockVaultIntent.VaultAction.UNLOCK, resultCallback)

		verify(launcher, times(1)).run(any())
		verify(getUnverifiedVaultConfigUseCase, never()).unsubscribe()
		assertThat(shownWaits, `is`(listOf<VaultModel?>(vaultModel)))
	}

	@Test
	fun testStartOnALeftScreenDoesNothing() {
		presenter.pause()

		inTest.start(vaultModel, UnlockVaultIntent.VaultAction.UNLOCK_FOR_BIOMETRIC_AUTH, resultCallback)

		verifyNoInteractions(getUnverifiedVaultConfigUseCase)
		assertThat(shownWaits, `is`(empty()))
		assertThat(inTest.isWaiting, `is`(false))
	}

	@Test
	fun testFailureEndsTheWaitAndShowsTheError() {
		val error = VaultConfigLoadException("broken")
		inTest.start(vaultModel, UnlockVaultIntent.VaultAction.UNLOCK, resultCallback)

		download().onError(error)

		assertThat(shownWaits, `is`(listOf(vaultModel, null)))
		verify(exceptionHandlers).handle(view, error)
		verify(activity, never()).startActivityForResult(any(), any())
	}

	@Test
	fun testUnsupportedKeyLoadingStrategyShowsTheLongMessage() {
		inTest.start(vaultModel, UnlockVaultIntent.VaultAction.CHANGE_PASSWORD, null)

		expectNotSupportedToast {
			download().onError(UnsupportedKeyLoadingStrategyException())
		}

		assertThat(shownWaits, `is`(listOf(vaultModel, null)))
		verifyNoInteractions(exceptionHandlers)
		verify(context, never()).startActivity(any())
	}

	@Test
	fun testSignInHidesTheWaitAndTheDownloadResumesWithTheSignedInCloud() {
		whenever(authenticationExceptionHandler.handleAuthenticationException(eq(presenter), any(), eq(authenticatedCallback))).thenReturn(true)
		inTest.start(vaultModel, UnlockVaultIntent.VaultAction.UNLOCK, resultCallback)

		download().onError(VaultConfigLoadException("sign in"))

		assertThat(shownWaits, `is`(listOf(vaultModel, null)))
		verifyNoInteractions(exceptionHandlers)

		val cloud = mock<Cloud>()
		whenever(cloud.type()).thenReturn(CloudType.WEBDAV)
		inTest.onAuthenticated(signedIn(cloud), signInRequests.single())

		assertThat(shownWaits, `is`(listOf(vaultModel, null, vaultModel)))
		val vaults = argumentCaptor<Vault>()
		verify(getUnverifiedVaultConfigUseCase, times(2)).withVault(vaults.capture())
		assertThat(vaults.secondValue.cloud, `is`(sameInstance(cloud)))

		// a second failure is not sent to the sign-in again
		expectNotSupportedToast {
			download(1).onError(UnsupportedKeyLoadingStrategyException())
		}
		verify(authenticationExceptionHandler, times(1)).handleAuthenticationException(any(), any(), any())
		assertThat(shownWaits, `is`(listOf(vaultModel, null, vaultModel, null)))
	}

	private fun aVault(id: Long, name: String): Vault {
		return Vault.aVault() //
			.withId(id) //
			.withPosition(id.toInt()) //
			.withName(name) //
			.withPath("/$name") //
			.withCloudType(CloudType.WEBDAV) //
			.build()
	}

	private fun download(index: Int = 0): ResultHandler<Optional<UnverifiedVaultConfig>> {
		val handler = argumentCaptor<ResultHandler<Optional<UnverifiedVaultConfig>>>()
		verify(launcher, Mockito.atLeast(index + 1)).run(handler.capture())
		return handler.allValues[index]
	}

	private fun signedIn(cloud: Cloud): ActivityResult {
		val cloudModel = mock<CloudModel>()
		whenever(cloudModel.toCloud()).thenReturn(cloud)
		val result = mock<ActivityResult>()
		whenever(result.isResultOk).thenReturn(true)
		whenever(result.getSingleResult(CloudModel::class.java)).thenReturn(cloudModel)
		return result
	}

	private fun expectNotSupportedToast(block: () -> Unit) {
		Mockito.mockStatic(Toast::class.java).use { toastStatic ->
			val toast = mock<Toast>()
			toastStatic.`when`<Toast> { Toast.makeText(context, R.string.error_vault_unlock_method_not_supported, Toast.LENGTH_LONG) }.thenReturn(toast)

			block()

			verify(toast).show()
		}
	}
}
