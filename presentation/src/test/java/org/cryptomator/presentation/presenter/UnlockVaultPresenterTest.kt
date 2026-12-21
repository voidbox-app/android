package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Context
import androidx.biometric.BiometricManager
import com.google.common.base.Optional
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.UnverifiedVaultConfig
import org.cryptomator.domain.Vault
import org.cryptomator.domain.usecases.vault.ChangePasswordUseCase
import org.cryptomator.domain.usecases.vault.DeleteVaultUseCase
import org.cryptomator.domain.usecases.vault.LockVaultUseCase
import org.cryptomator.domain.usecases.vault.PrepareUnlockUseCase
import org.cryptomator.domain.usecases.vault.RemoveStoredVaultPasswordsAndDisableBiometricAuthUseCase
import org.cryptomator.domain.usecases.vault.SaveVaultUseCase
import org.cryptomator.domain.usecases.vault.UnlockVaultUsingMasterkeyUseCase
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.intent.UnlockVaultIntent
import org.cryptomator.presentation.model.VaultModel
import org.cryptomator.presentation.ui.activity.view.UnlockVaultView
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import org.cryptomator.util.SharedPreferencesHandler
import org.cryptomator.util.crypto.CryptoMode
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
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
		whenever(prepareUnlockUseCase.withVault(any())).thenReturn(prepareUnlockLauncher)
		whenever(prepareUnlockLauncher.andUnverifiedVaultConfig(any())).thenReturn(prepareUnlockLauncher)
		inTest = UnlockVaultPresenter(
			changePasswordUseCase,
			deleteVaultUseCase,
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

	@Test
	fun testEncryptPasswordAsksForTheFingerprint() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.ENCRYPT_PASSWORD)

		inTest.setup()

		verify(view).getEncryptedPasswordWithBiometricAuthentication(vaultModel)
		verifyNoInteractions(prepareUnlockUseCase, unlockVaultUsingMasterkeyUseCase)
	}

	@Test
	fun testMasterkeyVaultAsksForThePassword() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.UNLOCK)
		whenever(intent.unverifiedVaultConfig()).thenReturn(masterkeyConfig)

		inTest.setup()

		verifyPasswordPath(Optional.of(masterkeyConfig))
	}

	@Test
	fun testVaultWithoutConfigAsksForThePassword() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.UNLOCK)

		inTest.setup()

		verifyPasswordPath(Optional.absent())
	}

	@Test
	fun testMasterkeyVaultShowsChangePasswordDialog() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.CHANGE_PASSWORD)
		whenever(intent.unverifiedVaultConfig()).thenReturn(masterkeyConfig)

		inTest.setup()

		verify(view).showChangePasswordDialog(vaultModel, masterkeyConfig)
		verify(view, never()).finish()
		verifyNoInteractions(prepareUnlockUseCase, unlockVaultUsingMasterkeyUseCase)
	}

	@Test
	fun testMasterkeyVaultWithoutSavedPasswordForBiometricAuthAsksForThePassword() {
		whenever(intent.vaultAction()).thenReturn(UnlockVaultIntent.VaultAction.UNLOCK_FOR_BIOMETRIC_AUTH)
		whenever(intent.unverifiedVaultConfig()).thenReturn(masterkeyConfig)

		inTest.setup()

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

			whenever(intent.unverifiedVaultConfig()).thenReturn(masterkeyConfig)
			inTest.setup()
		}

		verify(view).showBiometricDialog(vaultWithPassword)
		verify(view, never()).showEnterPasswordDialog(any())
		verify(view, never()).finish()
		// background unlock preparation is off, so the cloud is not touched before the fingerprint
		verifyNoInteractions(prepareUnlockUseCase, unlockVaultUsingMasterkeyUseCase)
	}

	private fun verifyPasswordPath(config: Optional<UnverifiedVaultConfig>) {
		verify(view).showEnterPasswordDialog(vaultModel)
		verify(prepareUnlockUseCase).withVault(vault)
		verify(prepareUnlockLauncher).andUnverifiedVaultConfig(config)
		verify(prepareUnlockLauncher).run(any())
		verify(view, never()).finish()
	}
}
