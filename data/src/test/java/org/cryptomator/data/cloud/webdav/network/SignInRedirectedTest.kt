package org.cryptomator.data.cloud.webdav.network

import com.burgstaller.okhttp.AuthenticationCacheInterceptor
import com.burgstaller.okhttp.digest.CachingAuthenticator
import com.burgstaller.okhttp.digest.Credentials
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.exception.authentication.WebDavSignInRedirectedException
import org.hamcrest.CoreMatchers
import org.hamcrest.MatcherAssert
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.concurrent.ConcurrentHashMap
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Authenticator
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response

class SignInRedirectedTest {

	private lateinit var configuredServer: MockWebServer
	private lateinit var redirectTarget: MockWebServer

	@BeforeEach
	fun setup() {
		configuredServer = MockWebServer()
		configuredServer.start()
		redirectTarget = MockWebServer()
		redirectTarget.start()
	}

	@AfterEach
	fun tearDown() {
		configuredServer.close()
		redirectTarget.close()
	}

	@Test
	@DisplayName("a challenge from another host the configured server redirects to is reported as a redirected sign-in")
	fun testChallengeOfAnotherHostIsReportedAsRedirectedSignIn() {
		configuredServer.enqueue(redirectTo(redirectTarget.url("/vault/").newBuilder().host("localhost").build()))
		redirectTarget.enqueue(basicChallenge())
		val cloud = cloudFor(configuredUrl())

		val response = redirectHandlerFor(configuredUrl()).executeFollowingRedirects(propfind(configuredUrl()))

		val thrown = assertThrows(WebDavSignInRedirectedException::class.java) { WebDavCompatibleHttpClient.failIfSignInRedirected(cloud, configuredUrl(), response) }
		MatcherAssert.assertThat(thrown.redirectOrigin, CoreMatchers.`is`("http://localhost:${redirectTarget.port}"))
		MatcherAssert.assertThat(thrown.message, CoreMatchers.not(CoreMatchers.containsString("localhost")))
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@CsvSource(
		"https://www.example.com/remote.php/dav/files/anna/?a=1#x, https://www.example.com",
		"https://www.example.com:443/dav/, https://www.example.com",
		"https://storage3.provider.example:8443/dav/, https://storage3.provider.example:8443",
		"http://example.com:80/dav/, http://example.com",
		"http://example.com:8080/dav/, http://example.com:8080",
		"https://anna:secret@example.com/dav/, https://example.com",
		"https://[::1]:8443/dav/, https://[::1]:8443",
		"https://[0:0:0:0:0:0:0:1]/dav/, https://[::1]",
		"https://bücher.example/dav/, https://xn--bcher-kva.example",
		"https://EXAMPLE.com/dav/, https://example.com",
	)
	fun testOriginOfTheRedirectTarget(url: String, origin: String) {
		MatcherAssert.assertThat(WebDavCompatibleHttpClient.originOf(url.toHttpUrl()), CoreMatchers.`is`(origin))
	}

	@Test
	@DisplayName("a challenge the configured server repeats after the credentials were sent is returned as it is")
	fun testRejectedCredentialsOfTheConfiguredHostAreReturnedAsTheyAre() {
		configuredServer.enqueue(basicChallenge())
		configuredServer.enqueue(basicChallenge())
		val cloud = cloudFor(configuredUrl())

		val response = redirectHandlerFor(configuredUrl()).executeFollowingRedirects(propfind(configuredUrl()))

		response.use {
			MatcherAssert.assertThat(WebDavCompatibleHttpClient.failIfSignInRedirected(cloud, configuredUrl(), it).code, CoreMatchers.`is`(401))
		}
		val authorizations = (0 until configuredServer.requestCount).map { configuredServer.takeRequest().headers["Authorization"] }
		MatcherAssert.assertThat(authorizations, CoreMatchers.`is`(listOf(null, BASIC_CREDENTIALS)))
	}

	@Test
	@DisplayName("other responses of another host are returned as they are")
	fun testOtherResponsesOfAnotherHostAreReturnedAsTheyAre() {
		configuredServer.enqueue(redirectTo(redirectTarget.url("/vault/").newBuilder().host("localhost").build()))
		redirectTarget.enqueue(MockResponse.Builder().code(207).build())
		val cloud = cloudFor(configuredUrl())

		val response = redirectHandlerFor(configuredUrl()).executeFollowingRedirects(propfind(configuredUrl()))

		response.use {
			MatcherAssert.assertThat(WebDavCompatibleHttpClient.failIfSignInRedirected(cloud, configuredUrl(), it).code, CoreMatchers.`is`(207))
		}
	}

	/**
	 * A redirected sign-in must be reported exactly when [ConfiguredHostAuthenticator] leaves the challenge unanswered.
	 */
	@ParameterizedTest(name = "configured {0}, challenge from {1}: authenticates = {2}")
	@CsvSource(
		"https://example.com/dav/, https://example.com/dav/, true",
		"https://example.com/dav/, https://example.com:8443/, true",
		"http://example.com/dav/, https://example.com/dav/, true",
		"http://example.com/dav/, http://example.com:8080/, true",
		"https://example.com/dav/, https://EXAMPLE.com/dav/, true",
		"https://example.com/dav/, http://example.com/dav/, false",
		"https://example.com/dav/, https://other.example/dav/, false",
		"https://example.com/dav/, https://example.com.other.example/, false",
		"https://example.com/dav/, https://sub.example.com/, false",
		"http://example.com/dav/, http://other.example/dav/, false",
		"https://example.com/dav/, https://example.com./dav/, false",
		"https://[::1]/dav/, https://[0:0:0:0:0:0:0:1]/dav/, true",
		"https://xn--bcher-kva.example/dav/, https://bücher.example/dav/, true",
	)
	fun testRedirectedSignInIsReportedExactlyWhenTheChallengeIsLeftUnanswered(configuredUrl: String, challengingUrl: String, authenticates: Boolean) {
		val authenticated = Request.Builder().url(challengingUrl).header("Authorization", BASIC_CREDENTIALS).build()
		val authenticator = ConfiguredHostAuthenticator(configuredUrl.toHttpUrl(), Authenticator { _, _ -> authenticated })
		val challenge = challengeFrom(challengingUrl)
		val cloud = cloudFor(configuredUrl.toHttpUrl())

		MatcherAssert.assertThat(authenticator.authenticate(null, challenge) != null, CoreMatchers.`is`(authenticates))
		if (authenticates) {
			MatcherAssert.assertThat(WebDavCompatibleHttpClient.failIfSignInRedirected(cloud, configuredUrl.toHttpUrl(), challenge), CoreMatchers.sameInstance(challenge))
		} else {
			assertThrows(WebDavSignInRedirectedException::class.java) { WebDavCompatibleHttpClient.failIfSignInRedirected(cloud, configuredUrl.toHttpUrl(), challenge) }
		}
	}

	private fun redirectHandlerFor(configuredUrl: HttpUrl): WebDavRedirectHandler {
		val authCache: Map<String, CachingAuthenticator> = ConcurrentHashMap()
		val client = OkHttpClient.Builder() //
			.followRedirects(false) //
			.authenticator(WebDavCompatibleHttpClient.httpAuthenticator(configuredUrl, Credentials(USERNAME, PASSWORD), authCache)) //
			.addInterceptor(AuthenticationCacheInterceptor(authCache)) //
			.build()
		return WebDavRedirectHandler(client)
	}

	private fun cloudFor(url: HttpUrl): WebDavCloud = WebDavCloud.aWebDavCloudCloud().withUrl(url.toString()).withUsername(USERNAME).withPassword("encrypted").build()

	private fun configuredUrl(): HttpUrl = configuredServer.url("/vault/").newBuilder().host("127.0.0.1").build()

	private fun propfind(url: HttpUrl): Request = Request.Builder().url(url).method("PROPFIND", null).build()

	private fun basicChallenge(): MockResponse = MockResponse.Builder().code(401).addHeader("WWW-Authenticate", "Basic realm=\"dav\"").build()

	private fun redirectTo(url: HttpUrl): MockResponse = MockResponse.Builder().code(302).addHeader("Location", url.toString()).build()

	private fun challengeFrom(url: String): Response {
		return Response.Builder() //
			.request(Request.Builder().url(url).build()) //
			.protocol(Protocol.HTTP_1_1) //
			.code(401) //
			.message("Unauthorized") //
			.build()
	}

	companion object {

		private const val USERNAME = "u"
		private const val PASSWORD = "p"
		private const val BASIC_CREDENTIALS = "Basic dTpw"

	}
}
