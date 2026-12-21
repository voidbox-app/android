package org.cryptomator.presentation.presenter

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.os.BundleCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.common.base.Optional
import org.cryptomator.domain.UnverifiedVaultConfig
import org.cryptomator.domain.Vault
import org.cryptomator.domain.exception.vaultconfig.UnsupportedKeyLoadingStrategyException
import org.cryptomator.domain.usecases.NoOpResultHandler
import org.cryptomator.domain.usecases.vault.GetUnverifiedVaultConfigUseCase
import org.cryptomator.generator.BoundCallback
import org.cryptomator.generator.Unsubscribable
import org.cryptomator.presentation.R
import org.cryptomator.presentation.intent.Intents
import org.cryptomator.presentation.intent.UnlockVaultIntent
import org.cryptomator.presentation.model.CloudModel
import org.cryptomator.presentation.model.CloudTypeModel
import org.cryptomator.presentation.model.VaultModel
import org.cryptomator.presentation.workflow.ActivityResult
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import java.io.Serializable
import javax.inject.Inject

/**
 * The wait between a tap on a locked vault and its unlock prompt: the tapped screen downloads the vault configuration
 * file and stays usable meanwhile, the unlock screen opens once the file is known. One vault waits at a time.
 */
class UnlockWait @Inject constructor(
	private val getUnverifiedVaultConfigUseCase: GetUnverifiedVaultConfigUseCase,
	private val authenticationExceptionHandler: AuthenticationExceptionHandler
) : Unsubscribable {

	fun interface Listener {

		fun onUnlockWaitChanged(vault: VaultModel?)

		/** The wait for [vault] ended with no prompt and no sign-in to follow: cancelled, moved or failed. */
		fun onUnlockWaitDropped(vault: VaultModel) {}
	}

	class Request(
		val vault: VaultModel,
		val action: UnlockVaultIntent.VaultAction,
		/** Receives the unlock screen's result; null opens it without expecting one. */
		val resultCallback: BoundCallback<*, out ActivityResult?>?
	) : Serializable

	private lateinit var presenter: Presenter<*>
	private lateinit var authenticatedCallback: (Request) -> BoundCallback<*, out ActivityResult?>
	private lateinit var listener: Listener

	private var request: Request? = null
	private var attachedTo: Activity? = null

	private val backCallback = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() {
			cancel()
		}
	}

	/**
	 * @param authenticatedCallback a callback of [presenter] that hands the cloud's sign-in result to [onAuthenticated]
	 */
	fun setup(presenter: Presenter<*>, authenticatedCallback: (Request) -> BoundCallback<*, out ActivityResult?>, listener: Listener) {
		this.presenter = presenter
		this.authenticatedCallback = authenticatedCallback
		this.listener = listener
	}

	val isWaiting: Boolean
		get() = request != null

	/** Null also while a local storage vault waits: its read is too short to show. */
	val visibleVault: VaultModel?
		get() = request?.vault?.takeUnless { it.cloudType == CloudTypeModel.LOCAL }

	fun isWaitingFor(vault: VaultModel): Boolean {
		return request?.vault?.vaultId == vault.vaultId
	}

	fun start(vault: VaultModel, action: UnlockVaultIntent.VaultAction, resultCallback: BoundCallback<*, out ActivityResult?>?) {
		// a screen the user left gets no prompt; ON_PAUSE only cancels waits that already exist
		if (presenter.isPaused || isWaitingFor(vault)) {
			return
		}
		cancel()
		begin(Request(vault, action, resultCallback), vault.toVault(), true)
	}

	fun cancel() {
		if (request != null) {
			getUnverifiedVaultConfigUseCase.unsubscribe()
			drop()
		}
	}

	fun onAuthenticated(result: ActivityResult, request: Request) {
		if (result.isResultOk) {
			cancel()
			val cloud = result.getSingleResult(CloudModel::class.java).toCloud()
			begin(request, Vault.aCopyOf(request.vault.toVault()).withCloud(cloud).build(), false)
		} else {
			listener.onUnlockWaitDropped(request.vault)
			result.getSingleResult(Throwable::class.java)?.let { presenter.showError(it) }
		}
	}

	/** Call from the presenter's resumed(): Back, ON_PAUSE and saved state need the resumed screen. */
	fun attach() {
		val activity = presenter.activity()
		if (attachedTo === activity) {
			return
		}
		attachedTo = activity
		if (activity !is ComponentActivity) {
			return
		}
		activity.onBackPressedDispatcher.addCallback(activity, backCallback)
		activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onPause(owner: LifecycleOwner) {
				if (!activity.isChangingConfigurations) {
					cancel()
				}
			}
		})
		activity.savedStateRegistry.registerSavedStateProvider(SAVED_STATE_KEY) { Bundle().apply { putSerializable(SAVED_REQUEST, request) } }
		activity.savedStateRegistry.consumeRestoredStateForKey(SAVED_STATE_KEY)
			?.let { BundleCompat.getSerializable(it, SAVED_REQUEST, Request::class.java) }
			?.let { start(it.vault, it.action, it.resultCallback) }
	}

	override fun unsubscribe() {
		getUnverifiedVaultConfigUseCase.unsubscribe()
		request = null
	}

	private fun begin(request: Request, vault: Vault, mayAuthenticate: Boolean) {
		attach()
		this.request = request
		changed()
		getUnverifiedVaultConfigUseCase //
			.withVault(vault) //
			.run(object : NoOpResultHandler<Optional<UnverifiedVaultConfig>>() {
				override fun onSuccess(unverifiedVaultConfig: Optional<UnverifiedVaultConfig>) {
					if (this@UnlockWait.request === request) {
						end()
						openUnlockScreen(request, unverifiedVaultConfig.orNull())
					}
				}

				override fun onError(e: Throwable) {
					if (this@UnlockWait.request === request) {
						end()
						if (!mayAuthenticate || !authenticationExceptionHandler.handleAuthenticationException(presenter, e, authenticatedCallback(request))) {
							listener.onUnlockWaitDropped(request.vault)
							showVaultConfigError(e)
						}
					}
				}
			})
	}

	private fun end() {
		request = null
		changed()
	}

	private fun drop() {
		val dropped = request
		end()
		dropped?.let { listener.onUnlockWaitDropped(it.vault) }
	}

	private fun changed() {
		backCallback.isEnabled = request != null
		listener.onUnlockWaitChanged(visibleVault)
	}

	private fun openUnlockScreen(request: Request, unverifiedVaultConfig: UnverifiedVaultConfig?) {
		val intent = Intents.unlockVaultIntent() //
			.withVaultModel(request.vault) //
			.withVaultAction(request.action) //
			.withUnverifiedVaultConfig(unverifiedVaultConfig)
		request.resultCallback?.let { presenter.requestActivityResult(it, intent) } ?: intent.startActivity(presenter)
	}

	private fun showVaultConfigError(e: Throwable) {
		if (e is UnsupportedKeyLoadingStrategyException) {
			Toast.makeText(presenter.context(), R.string.error_vault_unlock_method_not_supported, Toast.LENGTH_LONG).show()
		} else {
			presenter.showError(e)
		}
	}

	private companion object {

		const val SAVED_STATE_KEY = "org.cryptomator.presentation.presenter.UnlockWait"
		const val SAVED_REQUEST = "request"
	}
}
