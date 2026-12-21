package org.cryptomator.data.cloud.webdav.network

import android.content.Context
import com.burgstaller.okhttp.AuthenticationCacheInterceptor
import com.burgstaller.okhttp.CachingAuthenticatorDecorator
import com.burgstaller.okhttp.DispatchingAuthenticator
import com.burgstaller.okhttp.basic.BasicAuthenticator
import com.burgstaller.okhttp.digest.CachingAuthenticator
import com.burgstaller.okhttp.digest.Credentials
import com.burgstaller.okhttp.digest.DigestAuthenticator
import com.google.common.net.HttpHeaders
import org.cryptomator.data.cloud.okhttplogging.HttpLoggingInterceptor
import org.cryptomator.data.util.ConnectionLossRetry
import org.cryptomator.data.util.LocalNetworkAccess
import org.cryptomator.data.util.NetworkTimeout
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.UnableToDecryptWebdavPasswordException
import org.cryptomator.domain.exception.authentication.WebDavSignInRedirectedException
import org.cryptomator.util.SharedPreferencesHandler
import org.cryptomator.util.crypto.CredentialCryptor
import org.cryptomator.util.crypto.FatalCryptoException
import org.cryptomator.util.file.LruFileCacheUtil
import java.io.IOException
import java.net.HttpURLConnection
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.Authenticator
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import timber.log.Timber

internal class WebDavCompatibleHttpClient(private val cloud: WebDavCloud, context: Context) {

	private val configuredUrl: HttpUrl = cloud.url().toHttpUrlOrNull() ?: throw FatalBackendException("Cloud url shouldn't be null")
	private val webDavRedirectHandler: WebDavRedirectHandler
	private val uploadRedirectHandler: WebDavRedirectHandler

	@Throws(IOException::class)
	fun execute(requestBuilder: Request.Builder): Response {
		return execute(requestBuilder.build())
	}

	/**
	 * For requests that send a file: the server may take minutes to store a large body before it
	 * answers, so the response timeout is much longer, and [cancelled] aborts the request at once.
	 */
	@Throws(IOException::class)
	fun executeUpload(requestBuilder: Request.Builder, cancelled: () -> Boolean): Response {
		return failIfSignInRedirected(cloud, configuredUrl, uploadRedirectHandler.executeFollowingRedirects(requestBuilder.build(), cancelled))
	}

	@Throws(IOException::class)
	private fun execute(request: Request): Response {
		return failIfSignInRedirected(cloud, configuredUrl, webDavRedirectHandler.executeFollowingRedirects(request))
	}

	companion object {

		private const val UPLOAD_RESPONSE_TIMEOUT_MINUTES = 10L

		/**
		 * A challenge that [ConfiguredHostAuthenticator] leaves unanswered ends the request with 401 although the
		 * password may be right, so it is reported as a redirected sign-in: the configured address has to be changed,
		 * not the password. Both use the same rule, [mayReceiveCredentials].
		 */
		@Throws(WebDavSignInRedirectedException::class)
		fun failIfSignInRedirected(cloud: WebDavCloud, configuredUrl: HttpUrl, response: Response): Response {
			val url = response.request.url
			val leftUnanswered = !mayReceiveCredentials(configuredUrl, url)
			if (response.code == HttpURLConnection.HTTP_UNAUTHORIZED && leftUnanswered) {
				response.close()
				throw WebDavSignInRedirectedException(cloud, originOf(url))
			}
			return response
		}

		/** Scheme, host and a non-default port; path, query and user info are left out. */
		fun originOf(url: HttpUrl): String {
			return HttpUrl.Builder().scheme(url.scheme).host(url.host).port(url.port).build().toString().removeSuffix("/")
		}

		private fun httpClientFor(webDavCloud: WebDavCloud, context: Context, useLruCache: Boolean, lruCacheSize: Int): OkHttpClient {
			val authCache: Map<String, CachingAuthenticator> = ConcurrentHashMap()

			val builder = OkHttpClient() //
				.newBuilder() //
				.connectTimeout(NetworkTimeout.CONNECTION.timeout, NetworkTimeout.CONNECTION.unit) //
				.readTimeout(NetworkTimeout.READ.timeout, NetworkTimeout.READ.unit) //
				.writeTimeout(NetworkTimeout.WRITE.timeout, NetworkTimeout.WRITE.unit) //
				.followRedirects(false) //
				.addInterceptor(ConnectionLossRetry(context)) //
				.addInterceptor(LocalNetworkAccess(context)) //
				.addInterceptor(httpLoggingInterceptor(context)) //
				.authenticator(httpAuthenticator(context, webDavCloud, authCache)) //
				.addInterceptor(AuthenticationCacheInterceptor(authCache))
				.addInterceptor(UserAgentInterceptor())

			if (useLruCache) {
				val cache = Cache(LruFileCacheUtil(context).resolve(LruFileCacheUtil.Cache.WEBDAV), lruCacheSize.toLong())
				builder.cache(cache) //
					.addNetworkInterceptor(provideCacheInterceptor()) //
					.addInterceptor(provideOfflineCacheInterceptor())
			}

			val trustManager = if (usingWebDavWithSelfSignedCertificate(webDavCloud)) {
				val pinningTrustManager = PinningTrustManager(webDavCloud.certificate())
				builder.hostnameVerifier(pinningTrustManager.hostnameVerifier())
				pinningTrustManager
			} else {
				DefaultTrustManager()
			}
			builder.sslSocketFactory(SSLSocketFactories.from(trustManager), trustManager)

			return builder.build()
		}

		private fun provideOfflineCacheInterceptor(): Interceptor {
			return Interceptor { chain: Interceptor.Chain ->
				var request = chain.request()
				val cacheControl = CacheControl.Builder() //
					.maxAge(0, TimeUnit.DAYS) //
					.build()
				request = request.newBuilder() //
					.cacheControl(cacheControl) //
					.build()
				chain.proceed(request)
			}
		}

		private fun provideCacheInterceptor(): Interceptor {
			return Interceptor { chain: Interceptor.Chain ->
				val response = chain.proceed(chain.request())
				val cacheControl = CacheControl.Builder() //
					.maxAge(0, TimeUnit.DAYS) //
					.build()
				response.newBuilder() //
					.removeHeader("Pragma") //
					.removeHeader("Cache-Control") //
					.header(HttpHeaders.CACHE_CONTROL, cacheControl.toString()) //
					.build()
			}
		}

		private fun httpAuthenticator(context: Context, webDavCloud: WebDavCloud, authCache: Map<String, CachingAuthenticator>): Authenticator {
			val credentials = Credentials(webDavCloud.username(), decryptPassword(context, webDavCloud.password()))
			val configuredUrl = webDavCloud.url().toHttpUrlOrNull() ?: throw FatalBackendException("Cloud url shouldn't be null")
			return httpAuthenticator(configuredUrl, credentials, authCache)
		}

		fun httpAuthenticator(configuredUrl: HttpUrl, credentials: Credentials, authCache: Map<String, CachingAuthenticator>): Authenticator {
			val basicAuthenticator = BasicAuthenticator(credentials, StandardCharsets.UTF_8)
			val digestAuthenticator = DigestAuthenticator(credentials, StandardCharsets.UTF_8)
			val authenticator = DispatchingAuthenticator.Builder() //
				.with("digest", digestAuthenticator) //
				.with("basic", basicAuthenticator) //
				.build()
			return ConfiguredHostAuthenticator(configuredUrl, CachingAuthenticatorDecorator(authenticator, authCache))
		}

		@Throws(UnableToDecryptWebdavPasswordException::class)
		private fun decryptPassword(context: Context, password: String): String {
			return try {
				CredentialCryptor //
					.getInstance(context) //
					.decrypt(password)
			} catch (e: FatalCryptoException) {
				throw UnableToDecryptWebdavPasswordException(e)
			}
		}

		private fun httpLoggingInterceptor(context: Context): Interceptor {
			val logger = object : HttpLoggingInterceptor.Logger {
				override fun log(message: String) {
					Timber.tag("OkHttp").d(message)
				}
			}

			return HttpLoggingInterceptor(logger, context)
		}

		private fun usingWebDavWithSelfSignedCertificate(webDavCloud: WebDavCloud): Boolean {
			return webDavCloud.certificate() != null
		}
	}

	class UserAgentInterceptor : Interceptor {

		@Throws(IOException::class)
		override fun intercept(chain: Interceptor.Chain): Response {
			val originalRequest: Request = chain.request()
			val userAgent = "davfs2/1.5.2"
			val requestWithUserAgent = originalRequest.newBuilder().header("User-Agent", userAgent).build()
			return chain.proceed(requestWithUserAgent)
		}
	}

	init {
		val sharedPreferencesHandler = SharedPreferencesHandler(context)
		val httpClient = httpClientFor(cloud, context, sharedPreferencesHandler.useLruCache(), sharedPreferencesHandler.lruCacheSize())
		webDavRedirectHandler = WebDavRedirectHandler(httpClient)
		uploadRedirectHandler = WebDavRedirectHandler(httpClient.newBuilder().readTimeout(UPLOAD_RESPONSE_TIMEOUT_MINUTES, TimeUnit.MINUTES).build())
	}
}
