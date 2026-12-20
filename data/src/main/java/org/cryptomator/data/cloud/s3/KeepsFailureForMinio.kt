package org.cryptomator.data.cloud.s3

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response

/**
 * A workaround for how minio reports a failed request: it throws the cause of the `IOException` in place of the
 * exception itself whenever there is a cause, so the kind of failure (server not found, no answer in time) is lost.
 * Wrapped once more, the original failure is what minio passes on.
 */
internal class KeepsFailureForMinio : Interceptor {

	@Throws(IOException::class)
	override fun intercept(chain: Interceptor.Chain): Response {
		try {
			return chain.proceed(chain.request())
		} catch (e: IOException) {
			throw IOException(e)
		}
	}
}
