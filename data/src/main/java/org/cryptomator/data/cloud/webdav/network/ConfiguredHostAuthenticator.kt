package org.cryptomator.data.cloud.webdav.network

import java.io.IOException
import okhttp3.Authenticator
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * Answers authentication challenges only for requests to the host of the configured server. When the configured
 * server uses https, challenges received over http are not answered. Challenges from other hosts, such as a
 * redirect target, are left unanswered.
 *
 * The port is not compared, as it changes when a server redirects from http to https.
 */
internal class ConfiguredHostAuthenticator(private val configuredUrl: HttpUrl, private val delegate: Authenticator) : Authenticator {

	@Throws(IOException::class)
	override fun authenticate(route: Route?, response: Response): Request? {
		return if (mayReceiveCredentials(response.request.url)) {
			delegate.authenticate(route, response)
		} else {
			null
		}
	}

	private fun mayReceiveCredentials(url: HttpUrl): Boolean {
		val downgraded = configuredUrl.isHttps && !url.isHttps
		return url.host == configuredUrl.host && !downgraded
	}
}
