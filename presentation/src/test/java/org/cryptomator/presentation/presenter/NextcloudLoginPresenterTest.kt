package org.cryptomator.presentation.presenter

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import io.reactivex.android.plugins.RxAndroidPlugins
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.schedulers.Schedulers
import org.cryptomator.data.util.LocalNetworkAccess
import org.cryptomator.data.util.LocalNetworkAccessDeniedException
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.exception.CloudAlreadyExistsException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.authentication.LocalNetworkPermissionMissingException
import org.cryptomator.domain.exception.authentication.WebDavCertificateUntrustedAuthenticationException
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.cloud.AddOrChangeCloudConnectionUseCase
import org.cryptomator.domain.usecases.cloud.ConnectToWebDavUseCase
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.WebDavCloudModel
import org.cryptomator.presentation.ui.activity.view.NextcloudLoginView
import org.cryptomator.presentation.workflow.ActivityResult
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import org.cryptomator.presentation.workflow.PermissionsResult
import org.cryptomator.util.crypto.CredentialCryptor
import org.json.JSONObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.times
import org.mockito.kotlin.whenever
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

class NextcloudLoginPresenterTest {

	private val cloud = WebDavCloud.aWebDavCloudCloud().withUrl("https://192.168.178.20/remote.php/dav/files/alice").withUsername("alice").withPassword("encryptedSecret").build()
	private val connectToWebDavUseCase = mock<ConnectToWebDavUseCase>()
	private val connectToWebDavLauncher = mock<ConnectToWebDavUseCase.Launcher>()
	private val addOrChangeCloudConnectionUseCase = mock<AddOrChangeCloudConnectionUseCase>()
	private val addOrChangeCloudConnectionLauncher = mock<AddOrChangeCloudConnectionUseCase.Launcher>()
	private val activity = mock<Activity>()
	private val requests = mutableListOf<Request>()
	private val intentArguments = mutableListOf<List<Any?>>()
	private val authenticationExceptionHandler = mock<AuthenticationExceptionHandler>()
	private val exceptionHandlers = mock<ExceptionHandlers>()
	private val view = mock<NextcloudLoginView>()

	private lateinit var inTest: NextcloudLoginPresenter

	@BeforeEach
	fun setup() {
		whenever(view.activity()).thenReturn(activity)
		whenever(connectToWebDavUseCase.withCloud(any())).thenReturn(connectToWebDavLauncher)
		whenever(addOrChangeCloudConnectionUseCase.withCloud(any())).thenReturn(addOrChangeCloudConnectionLauncher)
		inTest = NextcloudLoginPresenter(addOrChangeCloudConnectionUseCase, connectToWebDavUseCase, authenticationExceptionHandler, exceptionHandlers)
		inTest.view = view
	}

	@AfterEach
	fun tearDown() {
		RxJavaPlugins.reset()
		RxAndroidPlugins.reset()
	}

	@Test
	fun testMissingPermissionIsRequestedBeforeTheLoginStarts() = withLocalNetworkDenied { activityCompat ->
		inTest.startLogin("https://192.168.178.20")

		activityCompat.verify { ActivityCompat.requestPermissions(any(), eq(arrayOf<String?>(Manifest.permission.ACCESS_LOCAL_NETWORK)), any()) }
		verify(view, never()).showError(any<Int>())
	}

	@Test
	fun testGrantedPermissionRestartsTheLogin() = withLocalNetworkDenied { activityCompat ->
		inTest.nextcloudLocalNetworkPermissionResult(PermissionsResult(mock(), true), "https://192.168.178.20")

		activityCompat.verify { ActivityCompat.requestPermissions(any(), eq(arrayOf<String?>(Manifest.permission.ACCESS_LOCAL_NETWORK)), any()) }
	}

	@Test
	fun testMissingLocalNetworkPermissionIsRequested() = withApprovedLogin {
		Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
			Mockito.mockStatic(ActivityCompat::class.java).use { activityCompat ->
				contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)

				approvedConnectResultHandler().onError(LocalNetworkPermissionMissingException(approvedCloud()))

				activityCompat.verify { ActivityCompat.requestPermissions(any(), eq(arrayOf<String?>(Manifest.permission.ACCESS_LOCAL_NETWORK)), any()) }
				verify(authenticationExceptionHandler, never()).handleAuthenticationExceptionOfUnsavedConnection(any(), any(), any())
				verify(exceptionHandlers, never()).handle(any(), any())
			}
		}
	}

	@Test
	fun testUntrustedCertificateIsHandledAsAnAuthenticationProblem() = withApprovedLogin {
		Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
			Mockito.mockStatic(ActivityCompat::class.java).use { activityCompat ->
				contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)
				val error = WebDavCertificateUntrustedAuthenticationException(approvedCloud(), "certificate")

				approvedConnectResultHandler().onError(error)

				verify(authenticationExceptionHandler).handleAuthenticationExceptionOfUnsavedConnection(any(), eq(error), any())
				activityCompat.verify({ ActivityCompat.requestPermissions(any(), any(), any()) }, never())
			}
		}
	}

	@Test
	fun testDeniedLocalNetworkPermissionDoesntRetryConnecting() = withApprovedLogin {
		val connected = approvedCloud()
		Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
			Mockito.mockStatic(ActivityCompat::class.java).use {
				contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)
				approvedConnectResultHandler().onError(LocalNetworkPermissionMissingException(connected))
			}
		}

		inTest.nextcloudWebDavLocalNetworkPermissionResult(PermissionsResult(mock(), false), connected)

		verify(connectToWebDavLauncher, times(1)).run(any())
		verify(addOrChangeCloudConnectionUseCase, never()).withCloud(any())
		verify(view, never()).finish()
	}

	@Test
	fun testDeniedLocalNetworkPermissionDoesntRestartTheLogin() {
		inTest.nextcloudLocalNetworkPermissionResult(PermissionsResult(mock(), false), "https://192.168.178.20")

		verifyNoInteractions(view)
	}

	@Test
	fun testSignInFinishesOnlyAfterTheConnectionIsStored() = withApprovedLogin {
		val connected = approvedCloud()
		approvedConnectResultHandler().onSuccess(null)

		verify(addOrChangeCloudConnectionUseCase).withCloud(connected)
		verify(activity, never()).setResult(any())
		verify(view, never()).finish()

		storeResultHandler().onSuccess(null)

		verify(activity).setResult(Activity.RESULT_OK)
		verify(view).finish()
	}

	@Test
	fun testAlreadyStoredConnectionIsTurnedAwayAndTheNewAppPasswordRevoked() = withApprovedLogin { intents ->
		val error = CloudAlreadyExistsException()

		approvedConnectResultHandler().onSuccess(null)
		storeResultHandler().onError(error)

		verify(addOrChangeCloudConnectionUseCase, times(1)).withCloud(any())
		val revokes = revokeRequests()
		assertEquals(1, revokes.size)
		assertEquals("https://cloud.example.com/ocs/v2.php/core/apppassword", revokes[0].url.toString())
		assertEquals("true", revokes[0].header("OCS-APIRequest"))
		assertEquals(basicAuthorization("firstAppPassword"), revokes[0].header("Authorization"))
		// the message is shown by the connection list the screen returns to
		val result = intents.constructed().last()
		verify(result).putExtra(NextcloudLoginPresenter.LOGIN_ERROR, error)
		verify(activity).setResult(Activity.RESULT_CANCELED, result)
		verify(view).finish()
		verify(exceptionHandlers, never()).handle(any(), any())
	}

	@Test
	fun testStoredConnectionKeepsItsAppPassword() = withApprovedLogin {
		approvedConnectResultHandler().onSuccess(null)
		storeResultHandler().onSuccess(null)

		assertTrue(revokeRequests().isEmpty())
		verify(activity).setResult(Activity.RESULT_OK)
		verify(view).finish()
	}

	@Test
	fun testFailedRevokeIsSwallowed() = withApprovedLogin(revoke = { throw IOException("unreachable") }) { intents ->
		val error = CloudAlreadyExistsException()

		approvedConnectResultHandler().onSuccess(null)
		storeResultHandler().onError(error)

		assertEquals(1, revokeRequests().size)
		verify(intents.constructed().last()).putExtra(NextcloudLoginPresenter.LOGIN_ERROR, error)
		verify(view).finish()
	}

	@Test
	fun testRevokeDoesntFollowRedirects() {
		val hits = Collections.synchronizedList(mutableListOf<String>())
		val server = ServerSocket(0, 0, InetAddress.getLoopbackAddress())
		// answers every request with a redirect to /elsewhere and remembers the requested paths
		val serving = Thread {
			while (!server.isClosed) {
				try {
					server.accept().use { socket ->
						val lines = socket.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }.toList()
						hits.add(lines.first().split(" ")[1])
						socket.getOutputStream().write("HTTP/1.1 302 Found\r\nLocation: /elsewhere\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
						socket.getOutputStream().flush()
					}
				} catch (e: IOException) {
					// closed at the end of the test
				}
			}
		}
		serving.start()
		try {
			withApprovedLogin(server = "http://127.0.0.1:${server.localPort}", start = "http://127.0.0.1:${server.localPort}", revoke = { it.proceed(it.request()) }) {
				approvedConnectResultHandler().onSuccess(null)
				storeResultHandler().onError(CloudAlreadyExistsException())

				assertEquals(listOf("/ocs/v2.php/core/apppassword"), hits.toList())
			}
		} finally {
			server.close()
			serving.join()
		}
	}

	@Test
	fun testOtherStoreFailureKeepsTheScreenUsable() = withApprovedLogin {
		val error = FatalBackendException("store failed")

		approvedConnectResultHandler().onSuccess(null)
		storeResultHandler().onError(error)

		assertTrue(revokeRequests().isEmpty())
		verify(activity, never()).setResult(any())
		verify(activity, never()).setResult(any(), any())
		verify(view, never()).finish()
		verify(view).showIdle()
		verify(exceptionHandlers).handle(view, error)
	}

	@Test
	fun testHttpsSignInPollsTheEndpointTheServerNamed() = withApprovedLogin(pollEndpoint = "https://login.example.com/login/v2/poll") {
		val polls = pollRequests()
		assertEquals(listOf("https://login.example.com/login/v2/poll"), polls.map { it.url.toString() })
		assertEquals("pollToken", (polls[0].body as FormBody).value(0))
		assertEquals("https://cloud.example.com/remote.php/dav/files/alice", approvedCloud().url())
	}

	@Test
	fun testHttpsSignInRefusesAPollEndpointOverHttp() = withApprovedLogin(pollEndpoint = "http://cloud.example.com/login/v2/poll") { intents ->
		assertTrue(pollRequests().isEmpty())
		assertTrue(intents.constructed().isEmpty())
		verify(view).showError(R.string.screen_nextcloud_login_msg_server_unreachable)
		verify(view, never()).showWaitingForApproval()
		verify(connectToWebDavUseCase, never()).withCloud(any())
	}

	@Test
	fun testHttpsSignInRefusesAServerOverHttp() = withApprovedLogin(server = "http://cloud.example.com") {
		assertEquals(1, pollRequests().size)
		verify(view).showError(R.string.screen_nextcloud_login_msg_server_unreachable)
		verify(connectToWebDavUseCase, never()).withCloud(any())
		verify(addOrChangeCloudConnectionUseCase, never()).withCloud(any())
		assertTrue(revokeRequests().isEmpty())
	}

	@Test
	@Timeout(10)
	fun testHttpsSignInRefusesAServerOverHttpAfterRepeatedPolls() {
		var polls = 0
		withApprovedLogin(server = "http://cloud.example.com", poll = { if (polls++ == 0) respond(it.request(), "[]", 404) else respond(it.request(), "credentials") }) {
			assertEquals(2, pollRequests().size)
			verify(view).showError(R.string.screen_nextcloud_login_msg_server_unreachable)
			verify(connectToWebDavUseCase, never()).withCloud(any())
			assertTrue(revokeRequests().isEmpty())
		}
	}

	@Test
	fun testHttpsSignInRefusesALoginPageOverHttp() = withApprovedLogin(loginUrl = "http://cloud.example.com/login/v2/flow/abc") { intents ->
		assertTrue(pollRequests().isEmpty())
		assertTrue(intents.constructed().isEmpty())
		verify(view).showError(R.string.screen_nextcloud_login_msg_server_unreachable)
		verify(view, never()).showWaitingForApproval()
	}

	@Test
	fun testBrowserOpensTheLoginPageInTheCheckedForm() = withApprovedLogin(loginUrl = " HTTPS://Cloud.Example.com/login/v2/flow/abc") {
		assertEquals(listOf(Intent.ACTION_VIEW, "https://cloud.example.com/login/v2/flow/abc"), intentArguments.single().map { it.toString() })
		assertEquals(1, pollRequests().size)
		verify(view, never()).showError(any<Int>())
	}

	@Test
	fun testHttpSignInRefusesALoginPageOfAnotherScheme() = withApprovedLogin(
		server = "http://cloud.example.com",
		start = "http://cloud.example.com",
		pollEndpoint = "http://cloud.example.com/login/v2/poll",
		loginUrl = "intent://cloud.example.com/login/v2/flow/abc#Intent;scheme=http;end"
	) { intents ->
		assertTrue(pollRequests().isEmpty())
		assertTrue(intents.constructed().isEmpty())
		verify(view).showError(R.string.screen_nextcloud_login_msg_server_unreachable)
		verify(view, never()).showWaitingForApproval()
	}

	@Test
	fun testSignInAtAnHttpAddressCompletes() = withApprovedLogin(server = "http://cloud.example.com", start = "http://cloud.example.com", pollEndpoint = "http://cloud.example.com/login/v2/poll", loginUrl = "http://cloud.example.com/login/v2/flow/abc") {
		assertEquals(listOf("http://cloud.example.com/login/v2/poll"), pollRequests().map { it.url.toString() })
		assertEquals("http://cloud.example.com/remote.php/dav/files/alice", approvedCloud().url())
		approvedConnectResultHandler().onSuccess(null)
		storeResultHandler().onSuccess(null)

		verify(activity).setResult(Activity.RESULT_OK)
		verify(view).finish()
	}

	// The tests below use OkHttp's own redirect handling against loopback servers without TLS. For an https sign-in the
	// start or poll request is moved to such a server below the scheme checks, so the hops seen there are plain http.

	@Test
	@Timeout(10)
	fun testHttpsSignInDoesntFollowAStartRedirectThatChangesTheScheme() {
		val target = LocalServer("HTTP/1.1 200 OK\r\nContent-Length: 4\r\nConnection: close\r\n\r\nflow")
		val start = LocalServer("HTTP/1.1 308 Permanent Redirect\r\nLocation: https://127.0.0.1:${target.port}/index.php/login/v2\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
		try {
			withApprovedLogin(startAnswer = { it.proceed(it.request().newBuilder().url("http://127.0.0.1:${start.port}/index.php/login/v2").build()) }) { intents ->
				assertEquals(listOf("POST /index.php/login/v2"), start.hits.toList())
				assertEquals(0, target.connections.get())
				assertTrue(pollRequests().isEmpty())
				assertTrue(intents.constructed().isEmpty())
				verify(view).showError(R.string.screen_nextcloud_login_msg_server_unreachable)
			}
		} finally {
			start.close()
			target.close()
		}
	}

	@Test
	@Timeout(10)
	fun testHttpsSignInFollowsAStartRedirectOnTheSameScheme() {
		val start = LocalServer { path ->
			if (path == "/index.php/login/v2") {
				"HTTP/1.1 307 Temporary Redirect\r\nLocation: /nextcloud/index.php/login/v2\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
			} else {
				"HTTP/1.1 200 OK\r\nContent-Length: 4\r\nConnection: close\r\n\r\nflow"
			}
		}
		try {
			withApprovedLogin(startAnswer = { it.proceed(it.request().newBuilder().url("http://127.0.0.1:${start.port}/index.php/login/v2").build()) }) {
				assertEquals(listOf("POST /index.php/login/v2", "POST /nextcloud/index.php/login/v2"), start.hits.toList())
				assertEquals(1, pollRequests().size)
				assertEquals("https://cloud.example.com/remote.php/dav/files/alice", approvedCloud().url())
				verify(view, never()).showError(any<Int>())
			}
		} finally {
			start.close()
		}
	}

	@Test
	@Timeout(10)
	fun testHttpSignInFollowsAStartRedirectToHttps() {
		val target = LocalServer("HTTP/1.1 200 OK\r\nContent-Length: 4\r\nConnection: close\r\n\r\nflow")
		val start = LocalServer("HTTP/1.1 308 Permanent Redirect\r\nLocation: https://127.0.0.1:${target.port}/index.php/login/v2\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
		try {
			withApprovedLogin(start = "http://127.0.0.1:${start.port}", startAnswer = { it.proceed(it.request()) }) {
				assertEquals(listOf("POST /index.php/login/v2"), start.hits.toList())
				// the TLS handshake with the plain loopback server fails after the connection is made
				assertEquals(1, target.connections.get())
			}
		} finally {
			start.close()
			target.close()
		}
	}

	@Test
	@Timeout(10)
	fun testPollRedirectIsNotFollowed() {
		// the redirect target would approve the login at once
		val elsewhere = LocalServer("HTTP/1.1 200 OK\r\nContent-Length: 11\r\nConnection: close\r\n\r\ncredentials")
		val pollServer = LocalServer("HTTP/1.1 307 Temporary Redirect\r\nLocation: http://localhost:${elsewhere.port}/login/v2/poll\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
		try {
			withApprovedLogin(start = "http://127.0.0.1:${pollServer.port}", pollEndpoint = "http://127.0.0.1:${pollServer.port}/login/v2/poll", poll = { it.proceed(it.request()) }) {
				assertEquals(listOf("POST /login/v2/poll token=pollToken"), pollServer.hits.toList())
				assertTrue(elsewhere.hits.isEmpty())
				verify(view).showError(R.string.screen_nextcloud_login_msg_server_unreachable)
				verify(connectToWebDavUseCase, never()).withCloud(any())
			}
		} finally {
			pollServer.close()
			elsewhere.close()
		}
	}

	@Test
	@Timeout(10)
	fun testHttpsSignInDoesntFollowAPollRedirect() {
		val elsewhere = LocalServer("HTTP/1.1 200 OK\r\nContent-Length: 11\r\nConnection: close\r\n\r\ncredentials")
		val pollServer = LocalServer("HTTP/1.1 307 Temporary Redirect\r\nLocation: http://localhost:${elsewhere.port}/login/v2/poll\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
		try {
			withApprovedLogin(poll = { it.proceed(it.request().newBuilder().url("http://127.0.0.1:${pollServer.port}/login/v2/poll").build()) }) {
				assertEquals(listOf("POST /login/v2/poll token=pollToken"), pollServer.hits.toList())
				assertEquals(0, elsewhere.connections.get())
				verify(view).showError(R.string.screen_nextcloud_login_msg_server_unreachable)
				verify(connectToWebDavUseCase, never()).withCloud(any())
			}
		} finally {
			pollServer.close()
			elsewhere.close()
		}
	}

	@Test
	fun testSecondLoginWithoutCancelIsntDisturbedByTheFirst() = withApprovedLogin {
		inTest.startLogin("https://cloud.example.com")
		val (first, second) = connectResultHandlers()

		first.onSuccess(null)

		verify(addOrChangeCloudConnectionUseCase, never()).withCloud(any())

		second.onSuccess(null)
		storeResultHandler().onError(CloudAlreadyExistsException())

		assertEquals(listOf(basicAuthorization("secondAppPassword")), revokeRequests().map { it.header("Authorization") })
	}

	@Test
	fun testCancelDuringTheConnectionTestAbandonsTheAttempt() = withApprovedLogin {
		val handler = approvedConnectResultHandler()

		inTest.cancelLogin()

		assertEquals(listOf(basicAuthorization("firstAppPassword")), revokeRequests().map { it.header("Authorization") })
		verify(view).showIdle()
		handler.onSuccess(null)
		handler.onError(FatalBackendException("late"))
		verify(addOrChangeCloudConnectionUseCase, never()).withCloud(any())
		verify(view, never()).finish()
		verify(activity, never()).setResult(any())
		verify(exceptionHandlers, never()).handle(any(), any())
		assertEquals(1, revokeRequests().size)
	}

	@Test
	fun testLatePermissionResultOfACancelledAttemptIsIgnored() = withApprovedLogin {
		val connected = approvedCloud()
		Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
			Mockito.mockStatic(ActivityCompat::class.java).use {
				contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)
				approvedConnectResultHandler().onError(LocalNetworkPermissionMissingException(connected))
			}
		}

		inTest.cancelLogin()
		inTest.nextcloudWebDavLocalNetworkPermissionResult(PermissionsResult(mock(), true), connected)

		verify(connectToWebDavLauncher, times(1)).run(any())
		verify(addOrChangeCloudConnectionUseCase, never()).withCloud(any())
		verify(view, never()).finish()
		assertEquals(1, revokeRequests().size)
	}

	@Test
	fun testLateCertificateResultOfACancelledAttemptIsIgnored() = withApprovedLogin {
		val connected = approvedCloud()
		whenever(authenticationExceptionHandler.handleAuthenticationExceptionOfUnsavedConnection(any(), any(), any())).thenReturn(true)
		approvedConnectResultHandler().onError(WebDavCertificateUntrustedAuthenticationException(connected, "certificate"))

		inTest.cancelLogin()
		inTest.handledAuthenticationNextcloud(certificateResult(WebDavCloud.aCopyOf(connected).withCertificate("certificate").build()), connected)

		verify(connectToWebDavLauncher, times(1)).run(any())
		verify(addOrChangeCloudConnectionUseCase, never()).withCloud(any())
		verify(view, never()).finish()
		assertEquals(1, revokeRequests().size)
	}

	@Test
	fun testCancelAfterTheStoreStartedLetsTheStoredConnectionKeepItsPassword() = withApprovedLogin {
		approvedConnectResultHandler().onSuccess(null)

		inTest.cancelLogin()

		assertTrue(revokeRequests().isEmpty())
		storeResultHandler().onSuccess(null)
		verify(activity).setResult(Activity.RESULT_OK)
		verify(view).finish()
		assertTrue(revokeRequests().isEmpty())
	}

	@Test
	fun testCancelAfterTheStoreStartedRevokesOnlyForADuplicate() = withApprovedLogin {
		approvedConnectResultHandler().onSuccess(null)

		inTest.cancelLogin()

		assertTrue(revokeRequests().isEmpty())
		storeResultHandler().onError(CloudAlreadyExistsException())

		assertEquals(listOf(basicAuthorization("firstAppPassword")), revokeRequests().map { it.header("Authorization") })
	}

	@Test
	fun testSecondLoginAfterACancelIsIndependent() = withApprovedLogin {
		inTest.cancelLogin()
		inTest.startLogin("https://cloud.example.com")
		val (first, second) = connectResultHandlers()

		second.onSuccess(null)
		first.onSuccess(null)
		first.onError(FatalBackendException("late"))
		storeResultHandler().onSuccess(null)

		verify(addOrChangeCloudConnectionUseCase, times(1)).withCloud(any())
		verify(activity).setResult(Activity.RESULT_OK)
		verify(view).finish()
		assertEquals(listOf(basicAuthorization("firstAppPassword")), revokeRequests().map { it.header("Authorization") })
	}

	@Test
	fun testFailedConnectionTestEndsTheAttempt() = withApprovedLogin {
		val connected = approvedCloud()
		approvedConnectResultHandler().onError(FatalBackendException("unreachable"))

		inTest.nextcloudWebDavLocalNetworkPermissionResult(PermissionsResult(mock(), true), connected)

		verify(connectToWebDavLauncher, times(1)).run(any())
		assertTrue(revokeRequests().isEmpty())
	}

	@Test
	fun testDeclinedCertificateEndsTheAttempt() = withApprovedLogin {
		val connected = approvedCloud()
		whenever(authenticationExceptionHandler.handleAuthenticationExceptionOfUnsavedConnection(any(), any(), any())).thenReturn(true)
		approvedConnectResultHandler().onError(WebDavCertificateUntrustedAuthenticationException(connected, "certificate"))

		inTest.handledAuthenticationNextcloud(ActivityResult(mock(), null, false), connected)
		inTest.nextcloudWebDavLocalNetworkPermissionResult(PermissionsResult(mock(), true), connected)

		verify(connectToWebDavLauncher, times(1)).run(any())
		assertTrue(revokeRequests().isEmpty())
	}

	@Test
	fun testLeavingDuringTheConnectionTestRevokesTheAppPassword() = withApprovedLogin {
		approvedConnectResultHandler()
		whenever(activity.isFinishing).thenReturn(true)

		inTest.destroyed()

		assertEquals(listOf(basicAuthorization("firstAppPassword")), revokeRequests().map { it.header("Authorization") })
	}

	@Test
	fun testLeavingAfterTheStoreStartedRevokesNothing() = withApprovedLogin {
		approvedConnectResultHandler().onSuccess(null)
		whenever(activity.isFinishing).thenReturn(true)

		inTest.destroyed()

		assertTrue(revokeRequests().isEmpty())
	}

	@Test
	fun testRecreationDuringTheConnectionTestRevokesNothing() = withApprovedLogin {
		approvedConnectResultHandler()
		whenever(activity.isFinishing).thenReturn(false)

		inTest.destroyed()

		assertTrue(revokeRequests().isEmpty())
	}

	@Test
	fun testRecreatedScreenContinuesAfterAGrantedPermission() {
		val recreated = recreatedPresenter()

		recreated.nextcloudWebDavLocalNetworkPermissionResult(PermissionsResult(mock(), true), cloud)

		verify(connectToWebDavUseCase).withCloud(cloud)
		connectResultHandlers()[0].onSuccess(null)
		storeResultHandler().onSuccess(null)
		verify(activity).setResult(Activity.RESULT_OK)
		verify(view).finish()
	}

	@Test
	fun testRecreatedScreenContinuesAfterAnAcceptedCertificate() {
		val recreated = recreatedPresenter()
		val withCertificate = WebDavCloud.aCopyOf(cloud).withCertificate("certificate").build()

		recreated.handledAuthenticationNextcloud(certificateResult(withCertificate), cloud)

		verify(connectToWebDavUseCase).withCloud(withCertificate)
		connectResultHandlers()[0].onSuccess(null)
		storeResultHandler().onSuccess(null)
		verify(activity).setResult(Activity.RESULT_OK)
		verify(view).finish()
	}

	@Test
	fun testRecreatedScreenTurnsAwayADuplicateWithoutRevoking() {
		Mockito.mockConstruction(Intent::class.java).use { intents ->
			val recreated = recreatedPresenter()
			val error = CloudAlreadyExistsException()

			recreated.nextcloudWebDavLocalNetworkPermissionResult(PermissionsResult(mock(), true), cloud)
			connectResultHandlers()[0].onSuccess(null)
			storeResultHandler().onError(error)

			verify(intents.constructed().single()).putExtra(NextcloudLoginPresenter.LOGIN_ERROR, error)
			verify(view).finish()
			assertTrue(requests.isEmpty())
		}
	}

	@Test
	fun testRecreatedScreenEndsAfterADeniedPermission() {
		recreatedPresenter().nextcloudWebDavLocalNetworkPermissionResult(PermissionsResult(mock(), false), cloud)

		verify(connectToWebDavUseCase, never()).withCloud(any())
		verify(addOrChangeCloudConnectionUseCase, never()).withCloud(any())
		verify(view, never()).finish()
	}

	@Test
	fun testRecreatedScreenEndsAfterADeclinedCertificate() {
		recreatedPresenter().handledAuthenticationNextcloud(ActivityResult(mock(), null, false), cloud)

		verify(connectToWebDavUseCase, never()).withCloud(any())
		verify(addOrChangeCloudConnectionUseCase, never()).withCloud(any())
		verify(view, never()).finish()
	}

	@Test
	fun testAppPasswordSurvivesTheLocalNetworkPermission() = withApprovedLogin {
		val connected = approvedCloud()
		Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
			Mockito.mockStatic(ActivityCompat::class.java).use {
				contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)
				approvedConnectResultHandler().onError(LocalNetworkPermissionMissingException(connected))
			}
		}

		inTest.nextcloudWebDavLocalNetworkPermissionResult(PermissionsResult(mock(), true), connected)
		connectResultHandlers()[1].onSuccess(null)
		storeResultHandler().onError(CloudAlreadyExistsException())

		assertEquals(listOf(basicAuthorization("firstAppPassword")), revokeRequests().map { it.header("Authorization") })
	}

	@Test
	fun testAppPasswordSurvivesAnAcceptedCertificate() = withApprovedLogin {
		val connected = approvedCloud()
		whenever(authenticationExceptionHandler.handleAuthenticationExceptionOfUnsavedConnection(any(), any(), any())).thenReturn(true)
		approvedConnectResultHandler().onError(WebDavCertificateUntrustedAuthenticationException(connected, "certificate"))

		inTest.handledAuthenticationNextcloud(certificateResult(WebDavCloud.aCopyOf(connected).withCertificate("certificate").build()), connected)
		connectResultHandlers()[1].onSuccess(null)
		storeResultHandler().onError(CloudAlreadyExistsException())

		assertEquals(listOf(basicAuthorization("firstAppPassword")), revokeRequests().map { it.header("Authorization") })
	}


	// signs in to a server that approves every login at once with a new app password; the revoke answer is up to the test
	private fun withApprovedLogin(
		server: String = "https://cloud.example.com",
		start: String = "https://cloud.example.com",
		pollEndpoint: String = "https://cloud.example.com/login/v2/poll",
		loginUrl: String = "https://cloud.example.com/login/v2/flow/abc",
		startAnswer: (Interceptor.Chain) -> Response = { respond(it.request(), "flow") },
		poll: (Interceptor.Chain) -> Response = { respond(it.request(), "credentials") },
		revoke: (Interceptor.Chain) -> Response = { respond(it.request(), "") },
		test: (MockedConstruction<Intent>) -> Unit
	) {
		RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
		RxAndroidPlugins.setInitMainThreadSchedulerHandler { Schedulers.trampoline() }
		RxAndroidPlugins.setMainThreadSchedulerHandler { Schedulers.trampoline() }
		val context = mock<Context>()
		whenever(context.applicationContext).thenReturn(context)
		whenever(view.context()).thenReturn(context)
		val cryptor = mock<CredentialCryptor>()
		whenever(cryptor.encrypt(any<String>())).thenAnswer { "encrypted-" + it.getArgument<String>(0) }
		val pollAnswer = mock<JSONObject>()
		whenever(pollAnswer.getString("endpoint")).thenReturn(pollEndpoint)
		whenever(pollAnswer.getString("token")).thenReturn("pollToken")
		val appPasswords = ArrayDeque(listOf("firstAppPassword", "secondAppPassword"))
		Mockito.mockConstruction(LocalNetworkAccess::class.java) { interceptor, _ ->
			whenever(interceptor.intercept(any())).thenAnswer { invocation ->
				val chain = invocation.getArgument<Interceptor.Chain>(0)
				val request = chain.request()
				requests.add(request)
				when (request.url.encodedPath) {
					"/index.php/login/v2" -> startAnswer(chain)
					"/login/v2/poll" -> poll(chain)
					else -> revoke(chain)
				}
			}
		}.use {
			Mockito.mockConstruction(JSONObject::class.java) { json, construction ->
				when (construction.arguments()[0]) {
					"flow" -> {
						whenever(json.getString("login")).thenReturn(loginUrl)
						whenever(json.getJSONObject("poll")).thenReturn(pollAnswer)
					}
					"credentials" -> {
						whenever(json.getString("server")).thenReturn(server)
						whenever(json.getString("loginName")).thenReturn("alice")
						whenever(json.getString("appPassword")).thenReturn(appPasswords.removeFirst())
					}
				}
			}.use {
				Mockito.mockStatic(Uri::class.java).use { uris ->
					uris.`when`<Uri> { Uri.parse(any()) }.thenAnswer { invocation ->
						mock<Uri>().also { uri -> whenever(uri.toString()).thenReturn(invocation.getArgument<String>(0)) }
					}
					Mockito.mockStatic(CredentialCryptor::class.java).use { cryptors ->
						cryptors.`when`<CredentialCryptor> { CredentialCryptor.getInstance(any()) }.thenReturn(cryptor)
						Mockito.mockConstruction(Intent::class.java) { _, construction -> intentArguments.add(construction.arguments()) }.use { intents ->
							inTest.startLogin(start)
							test(intents)
						}
					}
				}
			}
		}
	}

	private fun respond(request: Request, body: String, code: Int = 200): Response {
		return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("HTTP $code").body(body.toResponseBody()).build()
	}

	private fun revokeRequests(): List<Request> = requests.filter { it.method == "DELETE" }

	private fun pollRequests(): List<Request> = requests.filter { it.url.encodedPath == "/login/v2/poll" }

	// answers requests on the loopback address with the raw response for their path and remembers method, path and body
	private class LocalServer(private val answer: (String) -> String) {

		constructor(response: String) : this({ response })

		private val socket = ServerSocket(0, 0, InetAddress.getLoopbackAddress())
		val hits: MutableList<String> = Collections.synchronizedList(mutableListOf<String>())
		val connections = AtomicInteger()
		val port = socket.localPort

		private val serving = Thread {
			while (!socket.isClosed) {
				try {
					socket.accept().use { connection ->
						connections.incrementAndGet()
						connection.soTimeout = 500
						val reader = connection.getInputStream().bufferedReader()
						val lines = reader.lineSequence().takeWhile { it.isNotEmpty() }.toList()
						val length = lines.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }?.substringAfter(':')?.trim()?.toInt() ?: 0
						val body = CharArray(length)
						var read = 0
						while (read < length) {
							read += reader.read(body, read, length - read)
						}
						val requestLine = lines.first().split(" ")
						hits.add("${requestLine[0]} ${requestLine[1]} ${String(body)}".trim())
						connection.getOutputStream().write(answer(requestLine[1]).toByteArray())
						connection.getOutputStream().flush()
					}
				} catch (e: Exception) {
					// closed at the end of the test, or a connection that does not speak plain HTTP
				}
			}
		}

		init {
			serving.start()
		}

		fun close() {
			socket.close()
			serving.join()
		}
	}

	private fun basicAuthorization(appPassword: String) = "Basic " + Base64.getEncoder().encodeToString("alice:$appPassword".toByteArray())

	private fun recreatedPresenter(): NextcloudLoginPresenter {
		return NextcloudLoginPresenter(addOrChangeCloudConnectionUseCase, connectToWebDavUseCase, authenticationExceptionHandler, exceptionHandlers).also { it.view = view }
	}

	private fun certificateResult(cloud: WebDavCloud): ActivityResult {
		val extras = mock<Bundle>()
		whenever(extras.getBoolean(AuthenticateCloudPresenter.WEBDAV_ACCEPTED_UNTRUSTED_CERTIFICATE, false)).thenReturn(true)
		val intent = mock<Intent>()
		whenever(intent.extras).thenReturn(extras)
		whenever(intent.getSerializableExtra(Presenter.SINGLE_RESULT)).thenReturn(WebDavCloudModel(cloud))
		return ActivityResult(mock(), intent, true)
	}

	private fun approvedCloud(): WebDavCloud {
		val connected = argumentCaptor<WebDavCloud>()
		verify(connectToWebDavUseCase).withCloud(connected.capture())
		return connected.firstValue
	}

	private fun approvedConnectResultHandler(): ResultHandler<Void?> {
		assertEquals("encrypted-firstAppPassword", approvedCloud().password())
		return connectResultHandlers()[0]
	}

	private fun connectResultHandlers(): List<ResultHandler<Void?>> {
		val handler = argumentCaptor<ResultHandler<Void?>>()
		verify(connectToWebDavLauncher, atLeastOnce()).run(handler.capture())
		return handler.allValues
	}

	private fun storeResultHandler(): ResultHandler<Void?> {
		val handler = argumentCaptor<ResultHandler<Void?>>()
		verify(addOrChangeCloudConnectionLauncher).run(handler.capture())
		return handler.firstValue
	}

	private fun storeResultHandlers(): List<ResultHandler<Void?>> {
		val handler = argumentCaptor<ResultHandler<Void?>>()
		verify(addOrChangeCloudConnectionLauncher, atLeastOnce()).run(handler.capture())
		return handler.allValues
	}

	private fun withLocalNetworkDenied(test: (MockedStatic<ActivityCompat>) -> Unit) {
		RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
		RxAndroidPlugins.setInitMainThreadSchedulerHandler { Schedulers.trampoline() }
		RxAndroidPlugins.setMainThreadSchedulerHandler { Schedulers.trampoline() }
		val context = mock<Context>()
		whenever(context.applicationContext).thenReturn(context)
		whenever(view.context()).thenReturn(context)
		Mockito.mockConstruction(LocalNetworkAccess::class.java) { interceptor, _ ->
			whenever(interceptor.intercept(any())).thenThrow(LocalNetworkAccessDeniedException("192.168.178.20"))
		}.use {
			Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
				Mockito.mockStatic(ActivityCompat::class.java).use { activityCompat ->
					contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)
					test(activityCompat)
				}
			}
		}
	}
}
