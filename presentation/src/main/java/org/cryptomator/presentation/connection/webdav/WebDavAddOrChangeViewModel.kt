package org.cryptomator.presentation.connection.webdav

import android.os.Parcelable
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.NotFoundException
import org.cryptomator.domain.exception.authentication.AuthenticationException
import org.cryptomator.domain.exception.authentication.LocalNetworkPermissionMissingException
import org.cryptomator.domain.exception.authentication.WebDavSignInRedirectedException
import org.cryptomator.domain.usecases.CancelSignal
import org.cryptomator.domain.usecases.cloud.AddOrChangeCloudConnectionUseCase
import org.cryptomator.domain.usecases.cloud.ConnectToWebDavUseCase
import org.cryptomator.domain.usecases.cloud.GetCloudByIdUseCase
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.PermissionNotGrantedException
import org.cryptomator.presentation.screen.OperationRunner
import org.cryptomator.presentation.screen.ScreenViewModel
import org.cryptomator.util.ExceptionUtil
import java.util.concurrent.atomic.AtomicReference
import kotlin.jvm.optionals.getOrNull
import timber.log.Timber

data class WebDavAddOrChangeState(
	val loading: Boolean = false,
	val pendingContent: FormContent? = null,
	val connecting: Boolean = false,
	val redirectAddress: String? = null,
	val request: ConnectionRequest? = null,
	@StringRes val message: Int? = null,
	val error: Throwable? = null,
	val stored: Boolean = false,
	val connectionUnavailable: Boolean = false,
)

/** Plain classes on purpose: a data class would print the password, and so would the state that holds it. */
sealed interface FormContent {

	class StoredConnection(val address: String, val userName: String?, val password: String) : FormContent

	/** The state of the password field of the screen before a re-creation. Kept in memory only. */
	class PasswordSnapshot(val state: Parcelable) : FormContent
}

private class LoadedConnection(val content: FormContent.StoredConnection, val certificate: String?, val passwordFailure: Throwable?)

sealed interface ConnectionRequest {

	data object LocalNetworkPermission : ConnectionRequest

	class SignIn(val error: AuthenticationException) : ConnectionRequest
}

class WebDavAddOrChangeViewModel @AssistedInject constructor(
	@Assisted private val connectionId: Long?,
	private val getCloudById: GetCloudByIdUseCase,
	private val connectToWebDav: ConnectToWebDavUseCase,
	private val addOrChangeCloudConnection: AddOrChangeCloudConnectionUseCase,
	private val passwordCryptor: WebDavPasswordCryptor,
	operations: OperationRunner,
) : ScreenViewModel<WebDavAddOrChangeState>(WebDavAddOrChangeState(), operations) {

	@AssistedFactory
	interface Factory {

		fun create(connectionId: Long?): WebDavAddOrChangeViewModel
	}

	private var certificate: String? = null

	// operations take the connection and the typed password from here when they start, so that nothing queued holds a password
	@Volatile
	private var connection: WebDavCloud? = null
	private val typedPassword = AtomicReference<String?>()
	private var awaited: ConnectionRequest? = null

	init {
		connectionId?.let(::loadConnection)
	}

	private fun loadConnection(id: Long) {
		update { it.copy(loading = true) }
		viewModelScope.launch {
			attempt {
				runUseCase { signal -> readConnection(id, signal) }
			}.onSuccess { loaded ->
				certificate = loaded.certificate
				update { it.copy(loading = false, pendingContent = loaded.content, error = loaded.passwordFailure) }
			}.onFailure { error ->
				Timber.tag("WebDavAddOrChangeViewModel").e(error, "Failed to load the connection")
				update { it.copy(loading = false, connectionUnavailable = true) }
			}
		}
	}

	private fun readConnection(id: Long, signal: CancelSignal): LoadedConnection {
		val stored = getCloudById.withId(id).execute(signal) as WebDavCloud
		val password = runCatching { passwordCryptor.decrypt(stored.password()) }
		val content = FormContent.StoredConnection(stored.url(), stored.username(), password.getOrDefault(""))
		return LoadedConnection(content, stored.certificate(), password.exceptionOrNull())
	}

	fun contentTaken() = update { it.copy(pendingContent = null) }

	fun keepPassword(state: Parcelable) = update { it.copy(pendingContent = it.pendingContent ?: FormContent.PasswordSnapshot(state)) }

	fun forgetRedirectAddress() = update { it.copy(redirectAddress = null) }

	fun connect(address: String, userName: String, password: String) {
		if (current.loading || current.connecting || current.request != null || awaited != null || current.stored || current.pendingContent != null) {
			return
		}
		val problem = inputProblem(address, userName, password)
		update { it.copy(redirectAddress = null, message = problem) }
		if (problem == null) {
			typedPassword.set(password)
			testAndStore(
				WebDavCloud.aWebDavCloudCloud() //
					.withId(connectionId) //
					.withUrl(address.removeSuffix("/")) //
					.withUsername(userName) //
					.withCertificate(certificate) //
					.build()
			)
		}
	}

	@StringRes
	private fun inputProblem(address: String, userName: String, password: String): Int? = when {
		address.isEmpty() -> R.string.screen_webdav_settings_msg_url_must_not_be_empty
		address.toHttpUrlOrNull() == null -> R.string.screen_webdav_settings_msg_url_is_invalid
		userName.isEmpty() -> R.string.screen_webdav_settings_msg_username_must_not_be_empty
		password.isEmpty() -> R.string.screen_webdav_settings_msg_password_must_not_be_empty
		else -> null
	}

	private fun testAndStore(newConnection: WebDavCloud) {
		connection = newConnection
		update { it.copy(connecting = true) }
		viewModelScope.launch {
			attempt {
				runUseCase { signal -> connectToWebDav.withCloud(connectionWithEncryptedPassword()).execute(signal) }
				runUseCase { signal -> addOrChangeCloudConnection.withCloud(connectionInUse()).execute(signal) }
			}.onSuccess {
				connection = null
				update { it.copy(connecting = false, stored = true) }
			}.onFailure { error ->
				update { withFailure(it.copy(connecting = false), error) }
				if (current.request == null) {
					connection = null
				}
			}
		}
	}

	private fun connectionWithEncryptedPassword(): WebDavCloud {
		val entered = connectionInUse()
		val password = typedPassword.getAndSet(null) ?: return entered
		return WebDavCloud.aCopyOf(entered).withPassword(passwordCryptor.encrypt(password)).build().also { connection = it }
	}

	private fun connectionInUse(): WebDavCloud = connection ?: throw CancellationException()

	private fun withFailure(state: WebDavAddOrChangeState, error: Throwable): WebDavAddOrChangeState {
		val redirected = ExceptionUtil.extract(error, WebDavSignInRedirectedException::class.java).getOrNull()
		return when {
			ExceptionUtil.contains(error, LocalNetworkPermissionMissingException::class.java) -> state.copy(request = ConnectionRequest.LocalNetworkPermission)
			redirected != null -> state.copy(redirectAddress = redirected.redirectOrigin)
			// the connection check only requests the entered URL itself, so this means its path does not exist
			ExceptionUtil.contains(error, NotFoundException::class.java) -> state.copy(message = R.string.error_webdav_path_not_found)
			error is AuthenticationException -> state.copy(request = ConnectionRequest.SignIn(error))
			else -> state.copy(error = error)
		}
	}

	fun requestLaunched() {
		awaited = current.request
		update { it.copy(request = null) }
	}

	fun onLocalNetworkPermissionAnswered(granted: Boolean) {
		if (awaited != ConnectionRequest.LocalNetworkPermission) {
			return
		}
		awaited = null
		if (granted) {
			connection?.let { testAndStore(it) }
		} else {
			connection = null
			update { it.copy(error = PermissionNotGrantedException(R.string.permission_snackbar_local_network)) }
		}
	}

	fun onSignInFinished(acceptedCertificate: String?) {
		if (awaited !is ConnectionRequest.SignIn) {
			return
		}
		awaited = null
		if (acceptedCertificate != null) {
			connection?.let { testAndStore(WebDavCloud.aCopyOf(it).withCertificate(acceptedCertificate).build()) }
		} else {
			connection = null
		}
	}

	fun messageShown() = update { it.copy(message = null) }

	fun errorShown() = update { it.copy(error = null) }

	override fun onCleared() {
		connection = null
		typedPassword.set(null)
		awaited = null
		update { it.copy(pendingContent = null, request = null) }
	}

	companion object {

		/** Whether the address as typed is a plain http one; spaces around it are ignored, as they are on "Connect". */
		fun isHttpAddress(address: CharSequence?): Boolean = address?.trim()?.startsWith("http://", ignoreCase = true) == true
	}
}
