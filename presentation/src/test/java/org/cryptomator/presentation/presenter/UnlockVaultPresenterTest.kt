package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.biometric.BiometricManager
import com.google.common.base.Optional
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.UnverifiedVaultConfig
import org.cryptomator.domain.Vault
import org.cryptomator.domain.exception.vaultconfig.UnsupportedKeyLoadingStrategyException
import org.cryptomator.domain.exception.vaultconfig.VaultConfigLoadException
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.vault.ChangePasswordUseCase
import org.cryptomator.domain.usecases.vault.DeleteVaultUseCase
import org.cryptomator.domain.usecases.vault.GetUnverifiedVaultConfigUseCase
import org.cryptomator.domain.usecases.vault.LockVaultUseCase
import org.cryptomator.domain.usecases.vault.PrepareUnlockUseCase
import org.cryptomator.domain.usecases.vault.RemoveStoredVaultPasswordsAndDisableBiometricAuthUseCase
import org.cryptomator.domain.usecases.vault.SaveVaultUseCase
import org.cryptomator.domain.usecases.vault.UnlockVaultUsingMasterkeyUseCase
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.intent.UnlockVaultIntent
import org.cryptomator.presentation.model.CloudModel
import org.cryptomator.presentation.model.VaultModel
import org.cryptomator.presentation.ui.activity.view.UnlockVaultView
import org.cryptomator.presentation.workflow.ActivityResult
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import org.cryptomator.util.SharedPreferencesHandler
import org.cryptomator.util.crypto.CryptoMode
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import java.net.URI

class UnlockVaultPresenterTest {

	private val vault = Vault.aVault() //
		.withId(1L) //
		.withPosition(1) //
		.withName("Personal") //
		.withPath("/personal") //
		.withCloudType(CloudType.LOCAL) //
		.build()
	private val vaultModel = VaultModel(vault)

	private val masterkeyConfig = UnverifiedVaultConfig("jwt", URI("masterkeyfile:masterkey"), 8)

	private val changePasswordUseCase = mock<ChangePasswordUseCase>()
	private val deleteVaultUseCase = mock<DeleteVaultUseCase>()
	private val getUnverifiedVaultConfigUseCase = mock<GetUnverifiedVaultConfigUseCase>()
	private val getUnverifiedVaultConfigLauncher = mock<GetUnverifiedVaultConfigUseCase.Launcher>()
	private val lockVaultUseCase = mock<LockVaultUseCase>()
	private val unlockVaultUsingMasterkeyUseCase = mock<UnlockVaultUsingMasterkeyUseCase>()
	private val prepareUnlockUseCase = mock<PrepareUnlockUseCase>()
	private val prepareUnlockLauncher = mock<PrepareUnlockUseCase.Launcher>()
	private val removeStoredVaultPasswordsAndDisableBiometricAuthUseCase = mock<RemoveStoredVaultPasswordsAndDisableBiometricAuthUseCase>()
	private val saveVaultUseCase = mock<SaveVaultUseCase>()
	private val sharedPreferencesHandler = mock<SharedPreferencesHandler>()
	private val activity = mock<Activity>()
	private val context = mock<Context>()
	private val view = mock<UnlockVaultView>()
	private val intent = mock<UnlockVaultIntent>()
	private val exceptionHandlers = mock<ExceptionHandlers>()

	private lateinit var inTest: UnlockVaultPresenter

	@BeforeEach
	fun setup() {
		whenever(view.activity()).thenReturn(activity)
		whenever(view.context()).thenReturn(context)
		whenever(intent.vaultModel()).thenReturn(vaultModel)
		whenever(getUnverifiedVaultConfigUseCase.withVault(any())).thenReturn(getUnverifiedVaultConfigLauncher)
		whenever(prepareUnlockUseCase.withVault(any())).thenReturn(prepareUnlockLauncher)
		whenever(prepareUnlockLauncher.andUnverifiedVaultConfig(any())).thenReturn(prepareUnlockLauncher)
		inTest = UnlockVaultPresenter(
			changePasswordUseCase,
			deleteVaultUseCase,
			getUnverifiedVaultConfigUseCase,
			lockVaultUseCase,
			unlockVaultUsingMasterkeyUseCase,
			prepareUnlockUseCase,
			removeStoredVaultPasswordsAndDisableBiometricAuthUseCase,
			saveVaultUseCase,
			mock<AuthenticationExceptionHandler>(),
			sharedPreferencesHandler,
			exceptionHandlers
		)
		inTest.intent = intent
		inTest.view = view
	}

	@ParameterizedTest
	@EnumSource(value = UnlockVaultIntent.VaultAction::class, names = ["UNLOCK", "UNLOCK_FOR_BIOMETRIC_AUTH", "CHANGE_PASSWORD"])
	fun testUnsupportedKeyLoadingStrategyShowsMessageAndFinishes(vaultAction: UnlockVaultIntent.VaultAction) {
		whenever(intent.vaultAction()).thenReturn(vaultAction)

		expectNotSupportedToast {
			inTest.setup()
			vaultConfigFailed(UnsupportedKeyLoadingStrategyException())
		}

		verifyVaultRejected()
	}

	@Test
	fun testOtherVaultConfigErrorGoesToExceptionHandlersAndFinishes() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.UNLOCK)
		val error = VaultConfigLoadException("broken")

		inTest.setup()
		vaultConfigFailed(error)

		verify(exceptionHandlers).handle(view, error)
		verify(activity).setResult(Activity.RESULT_CANCELED)
		verify(view).finish()
		verifyNoInteractions(prepareUnlockUseCase, unlockVaultUsingMasterkeyUseCase)
	}

	@Test
	fun testUnsupportedKeyLoadingStrategyAfterCloudAuthenticationShowsMessageAndFinishes() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.UNLOCK)
		val cloud = mock<Cloud>()
		whenever(cloud.type()).thenReturn(CloudType.LOCAL)
		val cloudModel = mock<CloudModel>()
		whenever(cloudModel.toCloud()).thenReturn(cloud)
		val result = mock<ActivityResult>()
		whenever(result.isResultOk).thenReturn(true)
		whenever(result.getSingleResult(CloudModel::class.java)).thenReturn(cloudModel)

		expectNotSupportedToast {
			inTest.authenticatedAfterGettingVaultConfig(result, vault)
			vaultConfigFailed(UnsupportedKeyLoadingStrategyException())
		}

		verifyVaultRejected()
	}

	@Test
	fun testEncryptPasswordDoesNotReadTheVaultConfig() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.ENCRYPT_PASSWORD)

		inTest.setup()

		verify(view).getEncryptedPasswordWithBiometricAuthentication(vaultModel)
		verifyNoInteractions(getUnverifiedVaultConfigUseCase)
	}

	@Test
	fun testMasterkeyVaultAsksForThePassword() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.UNLOCK)

		inTest.setup()
		vaultConfigRetrieved(Optional.of(masterkeyConfig))

		verifyPasswordPath(Optional.of(masterkeyConfig))
	}

	@Test
	fun testVaultWithoutConfigAsksForThePassword() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.UNLOCK)

		inTest.setup()
		vaultConfigRetrieved(Optional.absent())

		verifyPasswordPath(Optional.absent())
	}

	@Test
	fun testMasterkeyVaultShowsChangePasswordDialog() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.CHANGE_PASSWORD)

		inTest.setup()
		vaultConfigRetrieved(Optional.of(masterkeyConfig))

		verify(view).showChangePasswordDialog(vaultModel, masterkeyConfig)
		verify(view, never()).finish()
		verifyNoInteractions(prepareUnlockUseCase, unlockVaultUsingMasterkeyUseCase)
	}

	@Test
	fun testMasterkeyVaultWithoutSavedPasswordForBiometricAuthAsksForThePassword() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.UNLOCK_FOR_BIOMETRIC_AUTH)

		inTest.setup()
		vaultConfigRetrieved(Optional.of(masterkeyConfig))

		verifyPasswordPath(Optional.of(masterkeyConfig))
	}

	@Test
	fun testMasterkeyVaultWithSavedPasswordForBiometricAuthShowsBiometricDialog() {
		val vaultWithPassword = VaultModel(Vault.aCopyOf(vault).withSavedPassword("encrypted", CryptoMode.GCM).build())
		whenever(intent.vaultModel()).thenReturn(vaultWithPassword)
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.UNLOCK_FOR_BIOMETRIC_AUTH)

		Mockito.mockStatic(BiometricManager::class.java).use { biometricManagerStatic ->
			val biometricManager = mock<BiometricManager>()
			whenever(biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)).thenReturn(BiometricManager.BIOMETRIC_SUCCESS)
			biometricManagerStatic.`when`<BiometricManager> { BiometricManager.from(context) }.thenReturn(biometricManager)

			inTest.setup()
			vaultConfigRetrieved(Optional.of(masterkeyConfig))
		}

		verify(view).showBiometricDialog(vaultWithPassword)
		verify(view, never()).showEnterPasswordDialog(any())
		verify(view, never()).finish()
		// background unlock preparation is off, so the cloud is not touched before the fingerprint
		verifyNoInteractions(prepareUnlockUseCase, unlockVaultUsingMasterkeyUseCase)
	}

	private fun vaultConfigRetrieved(config: Optional<UnverifiedVaultConfig>) {
		verify(getUnverifiedVaultConfigUseCase).withVault(any())
		val handler = argumentCaptor<ResultHandler<Optional<UnverifiedVaultConfig>>>()
		verify(getUnverifiedVaultConfigLauncher).run(handler.capture())
		handler.firstValue.onSuccess(config)
	}

	private fun vaultConfigFailed(e: Throwable) {
		verify(getUnverifiedVaultConfigUseCase).withVault(any())
		val handler = argumentCaptor<ResultHandler<Optional<UnverifiedVaultConfig>>>()
		verify(getUnverifiedVaultConfigLauncher).run(handler.capture())
		handler.firstValue.onError(e)
	}

	private fun expectNotSupportedToast(block: () -> Unit) {
		Mockito.mockStatic(Toast::class.java).use { toastStatic ->
			val toast = mock<Toast>()
			toastStatic.`when`<Toast> { Toast.makeText(context, R.string.error_vault_unlock_method_not_supported, Toast.LENGTH_LONG) }.thenReturn(toast)

			block()

			verify(toast).show()
		}
	}

	private fun verifyVaultRejected() {
		verify(activity).setResult(Activity.RESULT_CANCELED)
		verify(view).finish()
		verify(view, never()).showEnterPasswordDialog(any())
		verify(view, never()).showBiometricDialog(any())
		verify(view, never()).showChangePasswordDialog(any(), any())
		verifyNoInteractions(prepareUnlockUseCase, unlockVaultUsingMasterkeyUseCase, changePasswordUseCase, saveVaultUseCase, deleteVaultUseCase, lockVaultUseCase, sharedPreferencesHandler, exceptionHandlers)
	}

	private fun verifyPasswordPath(config: Optional<UnverifiedVaultConfig>) {
		verify(view).showEnterPasswordDialog(vaultModel)
		verify(prepareUnlockUseCase).withVault(vault)
		verify(prepareUnlockLauncher).andUnverifiedVaultConfig(config)
		verify(prepareUnlockLauncher).run(any())
		verify(view, never()).finish()
	}
}
