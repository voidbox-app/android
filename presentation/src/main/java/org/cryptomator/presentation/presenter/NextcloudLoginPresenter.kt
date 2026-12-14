package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import org.cryptomator.data.util.LocalNetworkAccess
import org.cryptomator.data.util.LocalNetworkAccessDeniedException
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.di.PerView
import org.cryptomator.domain.exception.CloudAlreadyExistsException
import org.cryptomator.domain.exception.authentication.LocalNetworkPermissionMissingException
import org.cryptomator.domain.usecases.cloud.AddOrChangeCloudConnectionUseCase
import org.cryptomator.domain.usecases.cloud.ConnectToWebDavUseCase
import org.cryptomator.generator.Callback
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.CloudModel
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.model.ProgressStateModel
import org.cryptomator.presentation.ui.activity.view.NextcloudLoginView
import org.cryptomator.presentation.workflow.ActivityResult
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import org.cryptomator.presentation.workflow.PermissionsResult
import org.cryptomator.util.ExceptionUtil
import org.cryptomator.util.crypto.CredentialCryptor
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import io.reactivex.Completable
import io.reactivex.Single
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber

/**
 * Signs in to a Nextcloud server with Login Flow v2: the server hands out a login URL that is
 * opened in the browser, the app polls until the user approves, and the server returns an app
 * password. The result is stored as a regular WebDAV cloud pointing at the user's files.
 */
@PerView
class NextcloudLoginPresenter @Inject internal constructor( //
	private val addOrChangeCloudConnectionUseCase: AddOrChangeCloudConnectionUseCase,  //
	private val connectToWebDavUseCase: ConnectToWebDavUseCase,  //
	private val authenticationExceptionHandler: AuthenticationExceptionHandler,  //
	exceptionMappings: ExceptionHandlers
) : Presenter<NextcloudLoginView>(exceptionMappings) {

	// needs the view's context, so it is first used in startLogin on the main thread
	private val http by lazy {
		OkHttpClient.Builder() //
			.connectTimeout(15, TimeUnit.SECONDS) //
			.readTimeout(30, TimeUnit.SECONDS) //
			.addInterceptor(LocalNetworkAccess(context().applicationContext)) //
			.build()
	}

	private var flow: Disposable? = null

	// the approved login whose connection is tested and stored, with its plain app password; the cloud passed through
	// the callbacks holds the encrypted copy, which tells whether a result still belongs to this attempt
	private var attempt: SignInAttempt? = null

	private var hadAttempt = false

	// a flow started at an https address only accepts https addresses from the server
	private class LoginFlow(val loginUrl: String, val pollEndpoint: String, val pollToken: String, val httpsOnly: Boolean)

	private class Credentials(val server: String, val loginName: String, val appPassword: String)

	// ends the flow at once instead of polling on
	private class SignInRefusedException(message: String) : Exception(message)

	// credentials are null for an attempt taken over by a recreated screen: its app password cannot be revoked
	private class SignInAttempt(val encryptedPassword: String, val credentials: Credentials?) {

		var storeStarted = false
	}

	fun startLogin(serverInput: String) {
		val server = normalizeServer(serverInput)
		if (server == null) {
			Toast.makeText(context(), R.string.screen_nextcloud_login_msg_server_invalid, Toast.LENGTH_SHORT).show()
			return
		}
		flow?.dispose()
		view?.showProgress(ProgressModel(ProgressStateModel.AUTHENTICATION))
		val client = http
		flow = Single.fromCallable { initiate(client, server) } //
			.subscribeOn(Schedulers.io()) //
			.observeOn(AndroidSchedulers.mainThread()) //
			.subscribe({ loginFlow ->
				view?.showProgress(ProgressModel.COMPLETED)
				view?.showWaitingForApproval()
				startIntent(Intent(Intent.ACTION_VIEW, Uri.parse(loginFlow.loginUrl)))
				waitForApproval(loginFlow)
			}, { e ->
				view?.showProgress(ProgressModel.COMPLETED)
				view?.showIdle()
				if (ExceptionUtil.contains(e, LocalNetworkAccessDeniedException::class.java)) {
					requestLocalNetworkPermission(PermissionsResultCallbacks.nextcloudLocalNetworkPermissionResult(server))
				} else {
					Timber.tag("NextcloudLogin").e(e, "Login flow could not be started")
					view?.showError(if (e is SignInRefusedException) SIGN_IN_REFUSED_MESSAGE else R.string.screen_nextcloud_login_msg_server_unreachable)
				}
			})
	}

	@Callback
	fun nextcloudLocalNetworkPermissionResult(result: PermissionsResult, server: String) {
		if (result.granted()) {
			startLogin(server)
		}
	}

	private fun waitForApproval(loginFlow: LoginFlow) {
		flow = Single.fromCallable { pollUntilApproved(loginFlow) } //
			.subscribeOn(Schedulers.io()) //
			.observeOn(AndroidSchedulers.mainThread()) //
			.subscribe({ credentials ->
				val cloud = toCloud(credentials)
				attempt = SignInAttempt(cloud.password(), credentials)
				hadAttempt = true
				authenticate(cloud)
			}, { e ->
				view?.showIdle()
				if (e is SignInRefusedException) {
					Timber.tag("NextcloudLogin").e(e, "Login flow refused")
					view?.showError(SIGN_IN_REFUSED_MESSAGE)
				} else {
					Timber.tag("NextcloudLogin").e(e, "Login flow did not complete")
					view?.showError(R.string.screen_nextcloud_login_msg_timeout)
				}
			})
	}

	fun cancelLogin() {
		flow?.dispose()
		flow = null
		abandonAttempt()
		view?.showIdle()
	}

	// results of an abandoned attempt are ignored from here on; once its store has started, the app password may
	// belong to a stored connection, so the attempt is left to finish
	private fun abandonAttempt() {
		attempt?.takeUnless { it.storeStarted }?.let {
			attempt = null
			it.credentials?.let { credentials -> revokeAppPassword(credentials) }
		}
	}

	// a screen recreated while the permission dialog or the certificate screen was on top gets the result of the
	// attempt its predecessor started; a screen that had an attempt of its own keeps ignoring results of ended ones
	private fun adoptAttemptOf(cloud: WebDavCloud) {
		if (attempt == null && !hadAttempt) {
			attempt = SignInAttempt(cloud.password(), null)
			hadAttempt = true
		}
	}

	private fun attemptOf(cloud: Cloud): SignInAttempt? {
		return attempt?.takeIf { cloud is WebDavCloud && it.encryptedPassword == cloud.password() }
	}

	private fun releaseIssuedPasswordOf(cloud: Cloud): Credentials? {
		val held = attemptOf(cloud)
		if (held != null) {
			attempt = null
		}
		return held?.credentials
	}

	private fun normalizeServer(input: String): String? {
		var server = input.trim().trimEnd('/')
		if (server.isEmpty()) {
			return null
		}
		if (!server.startsWith("http://") && !server.startsWith("https://")) {
			server = "https://$server"
		}
		server = server.removeSuffix("/index.php").trimEnd('/')
		return if (server.toHttpUrlOrNull() != null) server else null
	}

	private fun initiate(http: OkHttpClient, server: String): LoginFlow {
		val httpsOnly = server.toHttpUrl().isHttps
		// a redirect that changes the scheme is not followed and comes back as the answer
		val client = if (httpsOnly) http.newBuilder().followSslRedirects(false).build() else http
		val request = Request.Builder() //
			.url("$server/index.php/login/v2") //
			.header("User-Agent", USER_AGENT) //
			.post(ByteArray(0).toRequestBody(null)) //
			.build()
		client.newCall(request).execute().use { response ->
			if (response.isRedirect) {
				throw SignInRefusedException("Login flow request answered with a redirect that is not followed (HTTP ${response.code})")
			}
			if (!response.isSuccessful) {
				throw IOException("Login flow request failed with HTTP ${response.code}")
			}
			val json = JSONObject(response.body?.string() ?: throw IOException("Empty login flow response"))
			val poll = json.getJSONObject("poll")
			// the browser is given only an http or https address, in the form it was checked in
			val loginUrl = json.getString("login").toHttpUrlOrNull() ?: throw SignInRefusedException("Login address is not an http or https address")
			val loginFlow = LoginFlow(loginUrl.toString(), poll.getString("endpoint"), poll.getString("token"), httpsOnly)
			if (httpsOnly && !(loginUrl.isHttps && isHttps(loginFlow.pollEndpoint))) {
				throw SignInRefusedException("Login flow of an https address names an http address")
			}
			return loginFlow
		}
	}

	private fun isHttps(url: String): Boolean {
		return url.toHttpUrlOrNull()?.isHttps == true
	}

	private fun pollUntilApproved(loginFlow: LoginFlow): Credentials {
		// the poll token goes to the endpoint the server named and nowhere else
		val client = http.newBuilder().followRedirects(false).build()
		val deadline = System.currentTimeMillis() + POLL_TIMEOUT_MS
		var lastFailure: String? = null
		while (System.currentTimeMillis() < deadline) {
			var delay = POLL_INTERVAL_MS
			try {
				val request = Request.Builder() //
					.url(loginFlow.pollEndpoint) //
					.header("User-Agent", USER_AGENT) //
					.post(FormBody.Builder().add("token", loginFlow.pollToken).build()) //
					.build()
				client.newCall(request).execute().use { response ->
					if (response.isSuccessful) {
						val credentials = parseCredentials(response.body?.string() ?: throw IOException("Empty poll response"))
						if (loginFlow.httpsOnly && !isHttps(credentials.server)) {
							throw SignInRefusedException("Login flow of an https address returned a server over http")
						}
						return credentials
					}
					if (response.isRedirect) {
						throw SignInRefusedException("Poll answered with a redirect (HTTP ${response.code})")
					}
					// 404 means "not approved yet". Anything else is not final either: Nextcloud throttles
					// frequent polls (429) and proxies hiccup, so back off and keep polling until the deadline.
					if (response.code != 404) {
						lastFailure = "HTTP ${response.code}"
						delay = response.header("Retry-After")?.toLongOrNull()?.times(1000L) ?: POLL_BACKOFF_MS
						Timber.tag("NextcloudLogin").w("Poll answered HTTP %d, retrying in %d ms", response.code, delay)
					}
				}
			} catch (e: IOException) {
				lastFailure = e.message
				delay = POLL_BACKOFF_MS
				Timber.tag("NextcloudLogin").w(e, "Poll failed, retrying in %d ms", delay)
			}
			Thread.sleep(delay)
		}
		throw IOException("Login was not approved within the time limit" + (lastFailure?.let { " (last failure: $it)" } ?: ""))
	}

	private fun parseCredentials(body: String): Credentials {
		val json = JSONObject(body)
		return Credentials(json.getString("server").trimEnd('/'), json.getString("loginName"), json.getString("appPassword"))
	}

	private fun toCloud(credentials: Credentials): WebDavCloud {
		val encryptedPassword = CredentialCryptor.getInstance(context()).encrypt(credentials.appPassword)
		return WebDavCloud.aWebDavCloudCloud() //
			.withUrl("${credentials.server}/remote.php/dav/files/${credentials.loginName}") //
			.withUsername(credentials.loginName) //
			.withPassword(encryptedPassword) //
			.build()
	}

	private fun authenticate(cloud: WebDavCloud) {
		view?.showProgress(ProgressModel(ProgressStateModel.AUTHENTICATION))
		connectToWebDavUseCase //
			.withCloud(cloud) //
			.run(object : DefaultResultHandler<Void?>() {
				override fun onSuccess(void: Void?) {
					attemptOf(cloud)?.let {
						it.storeStarted = true
						onCloudAuthenticated(cloud)
					}
				}

				override fun onError(e: Throwable) {
					if (attemptOf(cloud) == null) {
						return
					}
					view?.showProgress(ProgressModel.COMPLETED)
					view?.showIdle()
					if (ExceptionUtil.contains(e, LocalNetworkPermissionMissingException::class.java)) {
						requestLocalNetworkPermission(PermissionsResultCallbacks.nextcloudWebDavLocalNetworkPermissionResult(cloud))
					} else if (!authenticationExceptionHandler.handleAuthenticationExceptionOfUnsavedConnection(this@NextcloudLoginPresenter, e, ActivityResultCallbacks.handledAuthenticationNextcloud(cloud))) {
						releaseIssuedPasswordOf(cloud)
						super.onError(e)
					}
				}
			})
	}

	@Callback
	fun nextcloudWebDavLocalNetworkPermissionResult(result: PermissionsResult, cloud: WebDavCloud) {
		adoptAttemptOf(cloud)
		if (attemptOf(cloud) == null) {
			return
		}
		if (result.granted()) {
			authenticate(cloud)
		} else {
			releaseIssuedPasswordOf(cloud)
		}
	}

	// also called when the certificate was declined, to drop the app password of that attempt
	@Callback(dispatchResultOkOnly = false)
	fun handledAuthenticationNextcloud(result: ActivityResult, cloud: WebDavCloud) {
		adoptAttemptOf(cloud)
		if (attemptOf(cloud) == null) {
			return
		}
		if (result.intent()?.extras?.getBoolean(AuthenticateCloudPresenter.WEBDAV_ACCEPTED_UNTRUSTED_CERTIFICATE, false) == true) {
			authenticate((result.singleResult as CloudModel).toCloud() as WebDavCloud)
		} else {
			releaseIssuedPasswordOf(cloud)
		}
	}

	private fun onCloudAuthenticated(cloud: Cloud) {
		addOrChangeCloudConnectionUseCase //
			.withCloud(cloud) //
			.run(object : DefaultResultHandler<Void?>() {
				override fun onSuccess(void: Void?) {
					releaseIssuedPasswordOf(cloud)
					activity().setResult(Activity.RESULT_OK)
					finish()
				}

				override fun onError(e: Throwable) {
					if (e is CloudAlreadyExistsException) {
						// nothing was stored, so the app password just issued would stay unused in the account
						releaseIssuedPasswordOf(cloud)?.let { revokeAppPassword(it) }
						finishWithResult(LOGIN_ERROR, e)
					} else {
						releaseIssuedPasswordOf(cloud)
						view?.showProgress(ProgressModel.COMPLETED)
						view?.showIdle()
						showError(e)
					}
				}
			})
	}

	// best effort: a failed revoke changes nothing for the user
	private fun revokeAppPassword(credentials: Credentials) {
		// a redirect must not carry the app password to another address
		val client = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
		Completable.fromAction {
			val request = Request.Builder() //
				.url("${credentials.server}/ocs/v2.php/core/apppassword") //
				.header("User-Agent", USER_AGENT) //
				.header("OCS-APIRequest", "true") //
				.header("Authorization", okhttp3.Credentials.basic(credentials.loginName, credentials.appPassword, Charsets.UTF_8)) //
				.delete() //
				.build()
			client.newCall(request).execute().use { response ->
				if (!response.isSuccessful) {
					Timber.tag("NextcloudLogin").w("App password was not revoked: HTTP %d", response.code)
				}
			}
		} //
			.subscribeOn(Schedulers.io()) //
			.subscribe({}, { e -> Timber.tag("NextcloudLogin").w("App password was not revoked: %s", e.javaClass.simpleName) })
	}

	override fun destroyed() {
		flow?.dispose()
		flow = null
		// only a real finish ends the attempt; a screen destroyed to be recreated hands it to its successor
		if (view?.activity()?.isFinishing == true) {
			abandonAttempt()
		}
		attempt = null
		super.destroyed()
	}

	init {
		unsubscribeOnDestroy(addOrChangeCloudConnectionUseCase, connectToWebDavUseCase)
	}

	companion object {

		const val LOGIN_ERROR = "nextcloudLoginError"

		private const val USER_AGENT = "Voidbox"
		private const val POLL_INTERVAL_MS = 3000L
		private const val POLL_BACKOFF_MS = 10000L

		// Nextcloud keeps a login flow token for 20 minutes.
		private const val POLL_TIMEOUT_MS = 20L * 60L * 1000L

		private val SIGN_IN_REFUSED_MESSAGE = R.string.screen_nextcloud_login_msg_server_unreachable
	}
}
