package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.google.common.base.Optional
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.UnverifiedVaultConfig
import org.cryptomator.domain.Vault
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.vault.GetUnverifiedVaultConfigUseCase
import org.cryptomator.domain.usecases.vault.GetVaultListUseCase
import org.cryptomator.domain.usecases.vault.LockVaultUseCase
import org.cryptomator.domain.usecases.vault.SaveVaultUseCase
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.VaultModel
import org.cryptomator.presentation.ui.activity.view.BiometricAuthSettingsView
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import org.cryptomator.util.SharedPreferencesHandler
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

	private val vault = VaultModel(
		Vault.aVault() //
			.withId(1L) //
			.withPosition(1) //
			.withName("Personal") //
			.withPath("/Personal") //
			.withCloudType(CloudType.WEBDAV) //
			.build()
	)

	private val getUnverifiedVaultConfigUseCase = mock<GetUnverifiedVaultConfigUseCase>()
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
		inTest = BiometricAuthSettingsPresenter(
			mock<GetVaultListUseCase>(),
			mock<SaveVaultUseCase>(),
			mock<LockVaultUseCase>(),
			mock<ExceptionHandlers>(),
			mock<SharedPreferencesHandler>(),
			UnlockWait(getUnverifiedVaultConfigUseCase, mock<AuthenticationExceptionHandler>())
		)
		inTest.view = view
	}

	@Test
	fun testSwitchStaysOnWhenTheWaitEndsWithThePrompt() {
		inTest.updateVaultEntityWithChangedBiometricAuthSettings(vault, true)

		Mockito.mockConstruction(Intent::class.java).use {
			val handler = argumentCaptor<ResultHandler<Optional<UnverifiedVaultConfig>>>()
			verify(launcher).run(handler.capture())
			handler.firstValue.onSuccess(Optional.absent())
		}

		verify(activity).startActivityForResult(any(), any())
		verify(view, never()).showStoredBiometricAuthState(any())
	}
}
