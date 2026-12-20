package org.cryptomator.data.cloud.s3

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response

// minio throws the cause of an IOException in place of the exception itself, which loses the kind of failure;
// wrapped once more, the original failure is what minio passes on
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
