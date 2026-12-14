package org.cryptomator.presentation.presenter

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.exception.NotFoundException
import org.cryptomator.domain.exception.authentication.LocalNetworkPermissionMissingException
import org.cryptomator.domain.exception.authentication.WebDavCertificateUntrustedAuthenticationException
import org.cryptomator.domain.exception.authentication.WebDavSignInRedirectedException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.cryptomator.domain.usecases.ResultHandler
import org.cryptomator.domain.usecases.cloud.AddOrChangeCloudConnectionUseCase
import org.cryptomator.domain.usecases.cloud.ConnectToWebDavUseCase
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.ui.activity.view.WebDavAddOrChangeView
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import org.cryptomator.presentation.workflow.PermissionsResult
import org.cryptomator.util.crypto.CredentialCryptor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class WebDavAddOrChangePresenterTest {

	private val cloud = WebDavCloud.aWebDavCloudCloud().withUrl("https://192.168.178.20/webdav").withUsername("alice").withPassword("encryptedSecret").build()
	private val connectToWebDavUseCase = mock<ConnectToWebDavUseCase>()
	private val connectToWebDavLauncher = mock<ConnectToWebDavUseCase.Launcher>()
	private val addOrChangeCloudConnectionUseCase = mock<AddOrChangeCloudConnectionUseCase>()
	private val authenticationExceptionHandler = mock<AuthenticationExceptionHandler>()
	private val exceptionHandlers = mock<ExceptionHandlers>()
	private val view = mock<WebDavAddOrChangeView>()

	private lateinit var inTest: WebDavAddOrChangePresenter

	@BeforeEach
	fun setup() {
		whenever(view.activity()).thenReturn(mock())
		whenever(connectToWebDavUseCase.withCloud(any())).thenReturn(connectToWebDavLauncher)
		inTest = WebDavAddOrChangePresenter(addOrChangeCloudConnectionUseCase, connectToWebDavUseCase, authenticationExceptionHandler, exceptionHandlers)
		inTest.view = view
	}

	@Test
	fun testMissingLocalNetworkPermissionIsRequested() {
		Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
			Mockito.mockStatic(ActivityCompat::class.java).use { activityCompat ->
				contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)

				connectResultHandler().onError(LocalNetworkPermissionMissingException(cloud))

				activityCompat.verify { ActivityCompat.requestPermissions(any(), eq(arrayOf<String?>(Manifest.permission.ACCESS_LOCAL_NETWORK)), any()) }
				verify(authenticationExceptionHandler, never()).handleAuthenticationExceptionOfUnsavedConnection(any(), any(), any())
				verify(exceptionHandlers, never()).handle(any(), any())
			}
		}
	}

	@Test
	fun testUntrustedCertificateIsHandledAsAnAuthenticationProblem() {
		Mockito.mockStatic(ContextCompat::class.java).use { contextCompat ->
			Mockito.mockStatic(ActivityCompat::class.java).use { activityCompat ->
				contextCompat.`when`<Int> { ContextCompat.checkSelfPermission(any(), any()) }.thenReturn(PackageManager.PERMISSION_DENIED)
				val error = WebDavCertificateUntrustedAuthenticationException(cloud, "certificate")

				connectResultHandler().onError(error)

				verify(authenticationExceptionHandler).handleAuthenticationExceptionOfUnsavedConnection(any(), eq(error), any())
				activityCompat.verify({ ActivityCompat.requestPermissions(any(), any(), any()) }, never())
			}
		}
	}

	@ParameterizedTest(name = "editing a saved connection: {0}")
	@ValueSource(booleans = [false, true])
	fun testRedirectedSignInIsShownAtTheAddressField(editingSavedConnection: Boolean) {
		connectResultHandler(if (editingSavedConnection) 1L else null).onError(WebDavSignInRedirectedException(cloud, ADDRESS))

		verify(view).showSignInRedirected(ADDRESS)
		verify(authenticationExceptionHandler, never()).handleAuthenticationExceptionOfUnsavedConnection(any(), any(), any())
		verify(exceptionHandlers, never()).handle(any(), any())
		verify(addOrChangeCloudConnectionUseCase, never()).withCloud(any())
		verify(view, never()).finish()
	}

	@Test
	fun testMissingPathOfTheAddressIsShownAsItsOwnMessage() {
		connectResultHandler().onError(NotFoundException())

		verify(view).showMessage(R.string.error_webdav_path_not_found)
		verify(exceptionHandlers, never()).handle(any(), any())
		verify(authenticationExceptionHandler, never()).handleAuthenticationExceptionOfUnsavedConnection(any(), any(), any())
		verify(addOrChangeCloudConnectionUseCase, never()).withCloud(any())
		verify(view, never()).finish()
	}

	@Test
	fun testOtherAuthenticationErrorsAreStillHandedToTheAuthenticationScreen() {
		val error = WrongCredentialsException(cloud)

		connectResultHandler().onError(error)

		verify(authenticationExceptionHandler).handleAuthenticationExceptionOfUnsavedConnection(any(), eq(error), any())
		verify(view, never()).showSignInRedirected(any())
	}

	@Test
	fun testCopyingTheAddressPutsExactlyItIntoTheClipboard() {
		val context = mock<Context>()
		val clipboard = mock<ClipboardManager>()
		val clip = mock<ClipData>()
		whenever(view.context()).thenReturn(context)
		whenever(context.getSystemService(ClipboardManager::class.java)).thenReturn(clipboard)
		Mockito.mockStatic(ClipData::class.java).use { clipData ->
			Mockito.mockStatic(Toast::class.java).use { toast ->
				clipData.`when`<ClipData> { ClipData.newPlainText(any(), any()) }.thenReturn(clip)
				toast.`when`<Toast> { Toast.makeText(any(), any<Int>(), any()) }.thenReturn(mock())

				inTest.onCopyRedirectAddressClicked(ADDRESS)

				clipData.verify { ClipData.newPlainText(any(), eq(ADDRESS)) }
				verify(clipboard).setPrimaryClip(clip)
				// unit tests run with SDK_INT 0, so the notice of the app is shown
				toast.verify { Toast.makeText(context, R.string.error_sign_in_redirected_address_copied, Toast.LENGTH_SHORT) }
			}
		}
	}

	@Test
	fun testGrantedLocalNetworkPermissionRetriesConnecting() {
		inTest.webDavLocalNetworkPermissionResult(PermissionsResult(mock(), true), cloud)

		verify(connectToWebDavUseCase).withCloud(cloud)
		verify(connectToWebDavLauncher).run(any())
	}

	@Test
	fun testDeniedLocalNetworkPermissionDoesntRetry() {
		inTest.webDavLocalNetworkPermissionResult(PermissionsResult(mock(), false), cloud)

		verify(connectToWebDavUseCase, never()).withCloud(any())
	}

	@ParameterizedTest(name = "{0} connects with {1}")
	@CsvSource(
		"'http://192.168.178.20/webdav/', 'http://192.168.178.20/webdav'",
		"'https://192.168.178.20/webdav/', 'https://192.168.178.20/webdav'",
		"'HTTP://dav.example.com:8080', 'HTTP://dav.example.com:8080'",
	)
	fun testValidInputOfANewConnectionConnectsWithTheAddressAsTyped(urlPort: String, connectedUrl: String) {
		val cryptor = mock<CredentialCryptor>()
		whenever(cryptor.encrypt("secret")).thenReturn("encryptedSecret")
		whenever(view.context()).thenReturn(mock())
		Mockito.mockStatic(CredentialCryptor::class.java).use { cryptors ->
			cryptors.`when`<CredentialCryptor> { CredentialCryptor.getInstance(any()) }.thenReturn(cryptor)

			inTest.checkUserInput(urlPort, "alice", "secret", null, null)
		}

		verify(view).onCheckUserInputSucceeded(connectedUrl, "alice", "encryptedSecret", null, null)
	}

	@ParameterizedTest(name = "{0} is an http address: {1}")
	@CsvSource(
		"'http://dav.example.com', true",
		"'HTTP://dav.example.com', true",
		"'Http://dav.example.com:8080/webdav', true",
		"'  http://dav.example.com', true",
		"'https://dav.example.com', false",
		"'HTTPS://dav.example.com', false",
		"'', false",
		"'dav.example.com', false",
		"'http:/dav.example.com', false",
		"'httpx://dav.example.com', false",
	)
	fun testHttpAddress(urlPort: String, http: Boolean) {
		assertEquals(http, WebDavAddOrChangePresenter.isHttpAddress(urlPort))
	}

	@Test
	fun testNoTextIsNoHttpAddress() {
		assertEquals(false, WebDavAddOrChangePresenter.isHttpAddress(null))
	}

	private fun connectResultHandler(cloudId: Long? = null): ResultHandler<Void> {
		inTest.authenticate("alice", "encryptedSecret", "https://192.168.178.20/webdav", cloudId, null)
		val handler = argumentCaptor<ResultHandler<Void>>()
		verify(connectToWebDavLauncher).run(handler.capture())
		return handler.firstValue
	}

	companion object {

		private const val ADDRESS = "https://www.example.com"
	}
}
