package org.cryptomator.data.util

import android.content.Context
import android.net.ConnectivityManager
import org.cryptomator.util.ExceptionUtil
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import timber.log.Timber

/**
 * Repeats a request that failed because the device lost its network, once a network is back.
 *
 * A failure counts as a lost network only if the system reports it: the network the request started on is gone or
 * replaced. The connection usually fails a moment before the system reports the loss, so a failure is held for up to a
 * second to learn of it. A request that fails while its network stays up is not repeated: an unreachable server or a
 * server that drops the connection fails as without this interceptor, that second later.
 *
 * The request is sent again from its first byte. Requests that change something other than the content of one resource
 * are repeated only if they failed before they reached the server, as the server may have carried them out already.
 *
 * It waits for the network in pauses that double, [PAUSES_MS], and looks for a network after each. The pauses are
 * counted per request: a repeat that fails goes on with the next pause, so a request waits for a network for their sum
 * at most.
 *
 * @param activeNetwork the network connections go through at the moment, `null` if there is none
 * @param pause blocks for the given milliseconds
 */
class ConnectionLossRetry internal constructor(
	private val activeNetwork: () -> Any?,
	private val pause: (Long) -> Unit
) : Interceptor {

	constructor(context: Context) : this(
		activeNetwork = { context.getSystemService(ConnectivityManager::class.java)?.activeNetwork },
		pause = { Thread.sleep(it) }
	)

	@Throws(IOException::class)
	override fun intercept(chain: Interceptor.Chain): Response {
		val request = chain.request()
		val pauses = PAUSES_MS.iterator()
		while (true) {
			val networkAtStart = activeNetwork()
			try {
				return chain.proceed(request)
			} catch (e: IOException) {
				val call = chain.call()
				if (!mayBeRepeated(request, e) || !networkWasLost(networkAtStart, call) || !networkIsBack(pauses, call)) {
					throw e
				}
				Timber.tag("ConnectionLossRetry").i("Network is back, repeating the request")
			}
		}
	}

	private fun mayBeRepeated(request: Request, e: IOException): Boolean {
		if (request.body?.isOneShot() == true || !mayBeCausedByNetwork(e)) {
			return false
		}
		return request.method in METHODS_SAFE_TO_REPEAT || failedBeforeReachingServer(e)
	}

	private fun mayBeCausedByNetwork(e: IOException): Boolean {
		return NOT_CAUSED_BY_NETWORK.none { ExceptionUtil.contains(e, it) }
	}

	/**
	 * OkHttp sends a request again by itself after some failures and keeps the earlier ones as suppressed: a request
	 * that failed to connect in the end may have reached the server in an attempt before.
	 */
	private fun failedBeforeReachingServer(e: IOException): Boolean {
		return isConnectFailure(e) && e.suppressed.all { isConnectFailure(it) }
	}

	private fun isConnectFailure(e: Throwable): Boolean {
		return e is UnknownHostException || e is ConnectException
	}

	/**
	 * The connection usually fails a moment before the system reports the network as lost, hence the wait.
	 */
	private fun networkWasLost(networkAtStart: Any?, call: Call): Boolean {
		return waitUntil(LOSS_REPORT_WAIT_MS, call) {
			val network = activeNetwork()
			network == null || network != networkAtStart
		}
	}

	private fun networkIsBack(pauses: Iterator<Long>, call: Call): Boolean {
		while (pauses.hasNext()) {
			if (!pauseFor(pauses.next(), call)) {
				return false
			}
			if (activeNetwork() != null) {
				return true
			}
		}
		return false
	}

	/**
	 * @return `false` if the call was cancelled or the thread was interrupted meanwhile
	 */
	private fun pauseFor(durationMs: Long, call: Call): Boolean {
		waitUntil(durationMs, call) { false }
		return !call.isCanceled() && !Thread.currentThread().isInterrupted
	}

	/**
	 * @return `false` if [condition] wasn't met in time, the call was cancelled or the thread was interrupted
	 */
	private fun waitUntil(timeoutMs: Long, call: Call, condition: () -> Boolean): Boolean {
		var waitedMs = 0L
		while (true) {
			if (call.isCanceled()) {
				return false
			}
			if (condition()) {
				return true
			}
			if (waitedMs >= timeoutMs) {
				return false
			}
			try {
				pause(POLL_MS)
			} catch (e: InterruptedException) {
				Thread.currentThread().interrupt()
				return false
			}
			waitedMs += POLL_MS
		}
	}

	companion object {

		val PAUSES_MS = listOf(2_000L, 4_000L, 8_000L, 16_000L)

		private const val POLL_MS = 200L
		private const val LOSS_REPORT_WAIT_MS = 1_000L

		// repeating them leaves the same state on the server
		private val METHODS_SAFE_TO_REPEAT = setOf("GET", "HEAD", "OPTIONS", "PROPFIND", "PUT")

		private val NOT_CAUSED_BY_NETWORK = listOf(
			LocalNetworkAccessDeniedException::class.java,
			CertificateException::class.java,
			SSLPeerUnverifiedException::class.java,
			FileNotFoundException::class.java
		)
	}
}
