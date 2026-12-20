package org.cryptomator.domain.usecases.cloud

import org.cryptomator.domain.exception.CloudNodeAlreadyExistsException
import org.cryptomator.domain.exception.NoNetworkException
import org.cryptomator.domain.exception.ServerRefusedException
import org.cryptomator.domain.exception.authentication.WebDavServerNotFoundException
import org.cryptomator.util.ExceptionUtil
import org.cryptomator.util.ExceptionUtil.contains
import java.io.EOFException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Why one file of an upload wasn't uploaded.
 *
 * @param statusCode the HTTP status the server refused the file with for [Kind.SERVER_REFUSED], otherwise unused
 */
data class UploadFailure(val kind: Kind, val statusCode: Int = 0) {

	/**
	 * @param stopsUpload the files after it would fail the same way, so they are not sent
	 */
	enum class Kind(@get:JvmName("stopsUpload") val stopsUpload: Boolean) {
		NO_NETWORK(true),
		SERVER_NOT_FOUND(true),
		SERVER_TIMEOUT(true),
		SERVER_NOT_REACHED(true),
		SERVER_REFUSED(false),
		ALREADY_EXISTS(false),

		/**
		 * The connection broke while the file was sent, and the failure wasn't reported as a missing network. Some
		 * servers refuse a file that way, so the files after it are still sent.
		 */
		CONNECTION_BROKE(false),
		OTHER(false)
	}

	companion object {

		@JvmStatic
		fun of(e: Throwable): UploadFailure {
			val refused = ExceptionUtil.extract(e, ServerRefusedException::class.java).orElse(null)
			if (refused != null) {
				return UploadFailure(Kind.SERVER_REFUSED, refused.statusCode)
			}
			return UploadFailure(kindOf(e))
		}

		private fun kindOf(e: Throwable): Kind {
			return when {
				// carries how the request failed when the network was gone by the time it failed
				contains(e, NoNetworkException::class.java) -> Kind.NO_NETWORK
				contains(e, SocketTimeoutException::class.java) -> Kind.SERVER_TIMEOUT
				contains(e, WebDavServerNotFoundException::class.java) || contains(e, UnknownHostException::class.java) -> Kind.SERVER_NOT_FOUND
				contains(e, ConnectException::class.java) || contains(e, NoRouteToHostException::class.java) -> Kind.SERVER_NOT_REACHED
				contains(e, CloudNodeAlreadyExistsException::class.java) -> Kind.ALREADY_EXISTS
				// what a socket reports when its connection breaks; a failure to read the file on the device is none of
				// these
				contains(e, SocketException::class.java) || contains(e, SSLException::class.java) || contains(e, EOFException::class.java) -> Kind.CONNECTION_BROKE
				else -> Kind.OTHER
			}
		}
	}
}
