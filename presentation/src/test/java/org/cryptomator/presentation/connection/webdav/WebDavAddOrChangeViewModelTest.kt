package org.cryptomator.presentation.connection.webdav

import android.os.Parcelable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.exception.CloudAlreadyExistsException
import org.cryptomator.domain.exception.NotFoundException
import org.cryptomator.domain.exception.authentication.LocalNetworkPermissionMissingException
import org.cryptomator.domain.exception.authentication.WebDavCertificateUntrustedAuthenticationException
import org.cryptomator.domain.exception.authentication.WebDavSignInRedirectedException
import org.cryptomator.domain.usecases.cloud.AddOrChangeCloudConnectionUseCase
import org.cryptomator.domain.usecases.cloud.ConnectToWebDavUseCase
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.PermissionNotGrantedException
import org.cryptomator.presentation.model.WebDavCloudModel
import org.cryptomator.presentation.screen.OperationRunner
import org.cryptomator.util.crypto.UnrecoverableStorageKeyException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.security.UnrecoverableKeyException

@OptIn(ExperimentalCoroutinesApi::class)
class WebDavAddOrChangeViewModelTest {

	private val cloud = WebDavCloud.aWebDavCloudCloud().withId(1L).withUrl(ADDRESS).withUsername("alice").withPassword("encrypted").withCertificate("certificate").build()
	private val connection = mock<ConnectToWebDavUseCase.Launcher>()
	private val connectToWebDav = mock<ConnectToWebDavUseCase> { on { withCloud(any()) } doReturn connection }
	private val storing = mock<AddOrChangeCloudConnectionUseCase.Launcher>()
	private val addOrChange = mock<AddOrChangeCloudConnectionUseCase> { on { withCloud(any()) } doReturn storing }
	private val passwordCryptor = mock<WebDavPasswordCryptor> {
		on { encrypt("secret") } doReturn "encrypted"
		on { decryptOrEmpty("encrypted") } doReturn "secret"
	}

	@BeforeEach
	fun setup() = Dispatchers.setMain(UnconfinedTestDispatcher())

	@AfterEach
	fun tearDown() = Dispatchers.resetMain()

	@Test
	fun `the form closes only after the tested connection is stored`() {
		val inTest = form()
		var closedBeforeStoring = true
		whenever(storing.execute(any())).thenAnswer {
			closedBeforeStoring = inTest.state.value.stored
			null
		}

		inTest.connect("$ADDRESS/", "alice", "secret")

		assertFalse(closedBeforeStoring)
		assertEquals(WebDavAddOrChangeState(stored = true), inTest.state.value)
		val stored = argumentCaptor<WebDavCloud>().apply { verify(addOrChange).withCloud(capture()) }.firstValue
		assertEquals(listOf(null, ADDRESS, "alice", "encrypted", null), stored.values())
	}

	@Test
	fun `an error while storing is reported and leaves the form open`() {
		whenever(storing.execute(any())).thenAnswer { throw CloudAlreadyExistsException() }
		val inTest = form()

		inTest.connect(ADDRESS, "alice", "secret")

		assertTrue(inTest.state.value.error is CloudAlreadyExistsException)
		assertFalse(inTest.state.value.connecting)
		assertFalse(inTest.state.value.stored)
	}

	@Test
	fun `a password that cannot be encrypted is reported and the form can be sent again`() {
		whenever(passwordCryptor.encrypt("secret")).thenThrow(UnrecoverableStorageKeyException(UnrecoverableKeyException())).thenReturn("encrypted")
		val inTest = form()

		inTest.connect(ADDRESS, "alice", "secret")

		assertTrue(inTest.state.value.error is UnrecoverableStorageKeyException)
		assertFalse(inTest.state.value.connecting)
		verify(connectToWebDav, never()).withCloud(any())
		verify(addOrChange, never()).withCloud(any())

		inTest.errorShown()
		inTest.connect(ADDRESS, "alice", "secret")

		assertEquals(WebDavAddOrChangeState(stored = true), inTest.state.value)
	}

	@Test
	fun `a running test is not started a second time`() {
		val waiting = mutableListOf<Runnable>()
		val inTest = form(operations = OperationRunner({ waiting += it }, Dispatchers.Unconfined))

		inTest.connect(ADDRESS, "alice", "secret")
		inTest.connect(ADDRESS, "alice", "secret")

		assertTrue(inTest.state.value.connecting)
		assertEquals(1, waiting.size)
	}

	@Test
	fun `a redirected sign-in is shown at the address until it is edited`() {
		val inTest = formAfter(WebDavSignInRedirectedException(cloud, "https://www.example.com"))

		assertEquals(WebDavAddOrChangeState(redirectAddress = "https://www.example.com"), inTest.state.value)

		inTest.connect("", "alice", "secret")
		assertNull(inTest.state.value.redirectAddress)

		inTest.connect(ADDRESS, "alice", "secret")
		inTest.forgetRedirectAddress()
		assertNull(inTest.state.value.redirectAddress)
	}

	@Test
	fun `a missing path has its own message`() {
		val inTest = formAfter(NotFoundException())
		assertEquals(WebDavAddOrChangeState(message = R.string.error_webdav_path_not_found), inTest.state.value)

		inTest.messageShown()
		assertEquals(WebDavAddOrChangeState(), inTest.state.value)
	}

	@Test
	fun `a granted local network permission repeats the test, a denied one is explained`() {
		val inTest = formAfter(LocalNetworkPermissionMissingException(cloud))
		assertEquals(ConnectionRequest.LocalNetworkPermission, inTest.state.value.request)

		inTest.requestLaunched()
		inTest.connect(ADDRESS, "alice", "secret")
		inTest.onSignInFinished("certificate")
		verify(connectToWebDav).withCloud(any())

		inTest.onLocalNetworkPermissionAnswered(granted = true)
		verify(connectToWebDav, times(2)).withCloud(any())

		inTest.requestLaunched()
		inTest.onLocalNetworkPermissionAnswered(granted = false)
		verify(connectToWebDav, times(2)).withCloud(any())
		assertTrue(inTest.state.value.error is PermissionNotGrantedException)

		inTest.errorShown()
		assertEquals(WebDavAddOrChangeState(), inTest.state.value)
	}

	@Test
	fun `an accepted certificate repeats the test with it, a refused one does not`() {
		val inTest = formAfter(WebDavCertificateUntrustedAuthenticationException(cloud, "certificate"))
		assertTrue(inTest.state.value.request is ConnectionRequest.SignIn)

		inTest.requestLaunched()
		inTest.onSignInFinished("certificate")
		val repeated = argumentCaptor<WebDavCloud>().apply { verify(connectToWebDav, times(2)).withCloud(capture()) }.lastValue
		assertEquals(listOf(null, ADDRESS, "alice", "encrypted", "certificate"), repeated.values())

		inTest.requestLaunched()
		inTest.onSignInFinished(null)
		verify(connectToWebDav, times(2)).withCloud(any())
	}

	@Test
	fun `answers nobody waits for are ignored`() {
		val inTest = form()

		inTest.onSignInFinished("certificate")
		inTest.onLocalNetworkPermissionAnswered(granted = false)

		verify(connectToWebDav, never()).withCloud(any())
		assertEquals(WebDavAddOrChangeState(), inTest.state.value)
	}

	@Test
	fun `the password field crosses a re-creation but never replaces values the form has not taken`() {
		val snapshot = mock<Parcelable>()
		val inTest = form(stored = WebDavCloudModel(cloud))

		inTest.keepPassword(snapshot)
		inTest.connect(ADDRESS, "alice", "secret")
		verify(connectToWebDav, never()).withCloud(any())
		val stored = inTest.state.value.pendingContent as FormContent.StoredConnection
		assertEquals(listOf(ADDRESS, "alice", "secret"), listOf(stored.address, stored.userName, stored.password))

		inTest.contentTaken()
		inTest.keepPassword(snapshot)
		assertSame(snapshot, (inTest.state.value.pendingContent as FormContent.PasswordSnapshot).state)
	}

	@Test
	fun `an edited connection keeps its id and certificate`() {
		val inTest = form(stored = WebDavCloudModel(cloud)).apply { contentTaken() }

		inTest.connect("https://other.example.com", "bob", "secret")

		val stored = argumentCaptor<WebDavCloud>().apply { verify(addOrChange).withCloud(capture()) }.firstValue
		assertEquals(listOf(1L, "https://other.example.com", "bob", "encrypted", "certificate"), stored.values())
	}

	@Test
	fun `incomplete input is explained and not tested`() {
		val inTest = form()

		fun messageFor(address: String, userName: String, password: String) = inTest.connect(address, userName, password).let { inTest.state.value.message }

		assertEquals(R.string.screen_webdav_settings_msg_url_must_not_be_empty, messageFor("", "", ""))
		assertEquals(R.string.screen_webdav_settings_msg_url_is_invalid, messageFor("https://", "", ""))
		assertEquals(R.string.screen_webdav_settings_msg_username_must_not_be_empty, messageFor(ADDRESS, "", ""))
		assertEquals(R.string.screen_webdav_settings_msg_password_must_not_be_empty, messageFor(ADDRESS, "alice", ""))
		verify(connectToWebDav, never()).withCloud(any())
	}

	@ParameterizedTest(name = "{0} is an http address: {1}")
	@CsvSource(
		"'http://dav.example.com', true",
		"'HTTP://dav.example.com', true",
		"'  http://dav.example.com', true",
		"'https://dav.example.com', false",
		"'', false",
		"'httpx://dav.example.com', false",
	)
	fun `an http address is recognised as typed`(address: String, http: Boolean) {
		assertEquals(http, WebDavAddOrChangeViewModel.isHttpAddress(address))
	}

	private fun formAfter(failure: Exception): WebDavAddOrChangeViewModel {
		whenever(connection.execute(any())).thenAnswer { throw failure }
		return form().also { it.connect(ADDRESS, "alice", "secret") }.also { verify(addOrChange, never()).withCloud(any()) }
	}

	private fun form(stored: WebDavCloudModel? = null, operations: OperationRunner = OperationRunner({ it.run() }, Dispatchers.Unconfined)) =
		WebDavAddOrChangeViewModel(stored, connectToWebDav, addOrChange, passwordCryptor, operations)

	private fun WebDavCloud.values() = listOf(id(), url(), username(), password(), certificate())

	companion object {

		private const val ADDRESS = "https://192.168.178.20/webdav"
	}
}
