package org.cryptomator.presentation.model

import android.content.Context
import org.cryptomator.presentation.R
import java.io.Serializable
import java.net.HttpURLConnection

/**
 * Why an operation failed, as far as the user is told. The text is built by the app; neither the text of an exception
 * nor the answer of a server is shown.
 *
 * @param statusCode the HTTP status of the server's answer for [Kind.SERVER_REFUSED], otherwise unused
 */
data class FailureReasonModel(val kind: Kind, val statusCode: Int = 0) : Serializable {

	enum class Kind {
		FILE_TOO_LARGE, NO_SPACE_ON_SERVER, SERVER_TIMEOUT, SERVER_NOT_FOUND, NO_NETWORK, ALREADY_EXISTS, SERVER_REFUSED, UNKNOWN
	}

	fun text(context: Context): String {
		return when (kind) {
			Kind.FILE_TOO_LARGE -> context.getString(R.string.error_reason_file_too_large)
			Kind.NO_SPACE_ON_SERVER -> context.getString(R.string.error_reason_no_space_on_server)
			Kind.SERVER_TIMEOUT -> context.getString(R.string.error_reason_server_timeout)
			Kind.SERVER_NOT_FOUND -> context.getString(R.string.error_server_not_found)
			Kind.NO_NETWORK -> context.getString(R.string.error_no_network_connection)
			Kind.ALREADY_EXISTS -> context.getString(R.string.error_file_or_folder_exists)
			Kind.SERVER_REFUSED -> serverRefused(context)
			Kind.UNKNOWN -> context.getString(R.string.error_generic)
		}
	}

	private fun serverRefused(context: Context): String {
		if (statusCode == HttpURLConnection.HTTP_UNAUTHORIZED) {
			return context.getString(R.string.error_authentication_failed)
		}
		return STATUS_MEANINGS[statusCode] //
			?.let { context.getString(R.string.error_reason_server_refused, statusCode, context.getString(it)) } //
			?: context.getString(R.string.error_reason_server_refused_unknown_status, statusCode)
	}

	companion object {

		private val STATUS_MEANINGS = mapOf(
			400 to R.string.http_status_400,
			403 to R.string.http_status_403,
			404 to R.string.http_status_404,
			405 to R.string.http_status_405,
			409 to R.string.http_status_409,
			412 to R.string.http_status_412,
			423 to R.string.http_status_423,
			429 to R.string.http_status_429,
			500 to R.string.http_status_500,
			501 to R.string.http_status_501,
			502 to R.string.http_status_502,
			503 to R.string.http_status_503,
			504 to R.string.http_status_504
		)
	}
}
