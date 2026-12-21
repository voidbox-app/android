package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.google.common.base.Optional
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.UnverifiedVaultConfig
import org.cryptomator.domain.Vault
import org.cryptomator.domain.exception.vaultconfig.VaultConfigLoadException
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.vault.GetUnverifiedVaultConfigUseCase
import org.cryptomator.domain.usecases.vault.GetVaultListUseCase
import org.cryptomator.domain.usecases.vault.LockVaultUseCase
import org.cryptomator.domain.usecases.vault.SaveVaultUseCase
import org.cryptomator.generator.BoundCallback
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.VaultModel
import org.cryptomator.presentation.ui.activity.view.BiometricAuthSettingsView
import org.cryptomator.presentation.workflow.ActivityResult
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import org.cryptomator.util.SharedPreferencesHandler
import org.cryptomator.util.crypto.CryptoMode
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.`is`
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class BiometricAuthSettingsPresenterTest {

	private val vaultA = VaultModel(aVault(1L, "Personal"))
	private val vaultB = VaultModel(aVault(2L, "Work"))

	private val saveVaultUseCase = mock<SaveVaultUseCase>()
	private val saveVaultLauncher = mock<SaveVaultUseCase.Launcher>()
	private val getUnverifiedVaultConfigUseCase = mock<GetUnverifiedVaultConfigUseCase>()
	private val authenticationExceptionHandler = mock<AuthenticationExceptionHandler>()
	private val launcher = mock<GetUnverifiedVaultConfigUseCase.Launcher>()
	private val activity = mock<Activity>()
	private val context = mock<Context>()
	private val view = mock<BiometricAuthSettingsView>()

	private lateinit var inTest: BiometricAuthSettingsPresenter

	@BeforeEach
	fun setup() {
		whenever(view.activity()).thenReturn(activity)
		whenever(view.context()).thenReturn(context)
		whenever(getUnverifiedVaultConfigUseCase.withVault(any())).thenReturn(launcher)
		whenever(saveVaultUseCase.withVault(any())).thenReturn(saveVaultLauncher)
		inTest = BiometricAuthSettingsPresenter(
			mock<GetVaultListUseCase>(),
			saveVaultUseCase,
			mock<LockVaultUseCase>(),
			mock<ExceptionHandlers>(),
			mock<SharedPreferencesHandler>(),
			UnlockWait(getUnverifiedVaultConfigUseCase, authenticationExceptionHandler)
		)
		inTest.view = view
	}

	@Test
	fun testSwitchingOnAnotherVaultResetsTheSwitchOfTheVaultThatWaited() {
		inTest.updateVaultEntityWithChangedBiometricAuthSettings(vaultA, true)
		verify(view).showUnlockWait(vaultA)

		inTest.updateVaultEntityWithChangedBiometricAuthSettings(vaultB, true)

		verify(view).showStoredBiometricAuthState(vaultA)
		verify(view).showUnlockWait(vaultB)
	}

	@Test
	fun testSwitchStaysOnWhenTheWaitEndsWithThePrompt() {
		inTest.updateVaultEntityWithChangedBiometricAuthSettings(vaultA, true)

		Mockito.mockConstruction(Intent::class.java).use {
			val handler = argumentCaptor<ResultHandler<Optional<UnverifiedVaultConfig>>>()
			verify(launcher).run(handler.capture())
			handler.firstValue.onSuccess(Optional.absent())
		}

		verify(activity).startActivityForResult(any(), any())
		verify(view, never()).showStoredBiometricAuthState(any())
	}

	@Test
	fun testSwitchedOffThenFailedSwitchOnShowsTheStoredOffState() {
		// the screen was loaded with the switch on; its row still holds that model
		val loadedWithPassword = VaultModel(Vault.aCopyOf(vaultA.toVault()).withSavedPassword("encrypted", CryptoMode.GCM).build())

		inTest.updateVaultEntityWithChangedBiometricAuthSettings(loadedWithPassword, false)
		val saved = argumentCaptor<ResultHandler<Vault>>()
		verify(saveVaultLauncher).run(saved.capture())
		val storedWithoutPassword = Vault.aCopyOf(vaultA.toVault()).withSavedPassword(null, null).build()
		saved.firstValue.onSuccess(storedWithoutPassword)

		val shown = argumentCaptor<VaultModel>()
		verify(view).showSavedVault(shown.capture())
		assertThat(shown.firstValue.password, `is`(nullValue()))

		inTest.updateVaultEntityWithChangedBiometricAuthSettings(loadedWithPassword, true)
		val download = argumentCaptor<ResultHandler<Optional<UnverifiedVaultConfig>>>()
		verify(launcher).run(download.capture())
		download.firstValue.onError(VaultConfigLoadException("broken"))

		verify(view).showStoredBiometricAuthState(loadedWithPassword)
	}

	@Test
	fun testSignInEndedWithoutSuccessResetsTheSwitch() {
		val signIn = argumentCaptor<BoundCallback<*, *>>()
		whenever(authenticationExceptionHandler.handleAuthenticationException(any(), any(), signIn.capture())).thenReturn(true)
		inTest.updateVaultEntityWithChangedBiometricAuthSettings(vaultA, true)
		val download = argumentCaptor<ResultHandler<Optional<UnverifiedVaultConfig>>>()
		verify(launcher).run(download.capture())

		download.firstValue.onError(VaultConfigLoadException("sign in"))

		// the sign-in screen opens and the wait may resume after it
		verify(view, never()).showStoredBiometricAuthState(any())

		@Suppress("UNCHECKED_CAST")
		(signIn.firstValue as BoundCallback<Any, Any>).call(inTest, mock<ActivityResult>())

		verify(view).showStoredBiometricAuthState(vaultA)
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
}
