package org.cryptomator.data.util

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.sameInstance
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

class ConnectionLossRetryTest {

	private val wifi = Any()
	private val mobile = Any()

	private var network: Any? = wifi
	private var pauses = 0
	private var pausedMs = 0L
	private var onPause: () -> Unit = {}

	private val call = mock<Call>()
	private val inTest = ConnectionLossRetry(activeNetwork = { network }, pause = {
		pauses++
		pausedMs += it
		onPause()
	})

	@Test
	fun `a request that fails when the network is lost is repeated once a network is back`() {
		val request = put()
		val response = responseTo(request)
		val chain = chainFor(request)
		whenever(chain.proceed(any())).thenAnswer {
			network = null
			throw SocketException("Software caused connection abort")
		}.thenReturn(response)
		onPause = { if (pauses == 5) network = mobile }

		assertThat(inTest.intercept(chain), `is`(sameInstance(response)))
		verify(chain, times(2)).proceed(request)
	}

	@Test
	fun `a request that fails while its network stays up is not repeated`() {
		val request = put()
		val chain = chainFor(request)
		val failure = SocketException("Connection reset")
		whenever(chain.proceed(any())).thenThrow(failure)

		val thrown = assertThrows(IOException::class.java) { inTest.intercept(chain) }

		assertThat(thrown, `is`(sameInstance(failure)))
		verify(chain, times(1)).proceed(request)
	}

	@Test
	fun `gives up once every pause is used`() {
		val request = put()
		val chain = chainFor(request)
		whenever(chain.proceed(any())).thenAnswer {
			network = null
			throw SocketException("Software caused connection abort")
		}
		onPause = { network = mobile }

		assertThrows(IOException::class.java) { inTest.intercept(chain) }

		verify(chain, times(1 + ConnectionLossRetry.PAUSES_MS.size)).proceed(request)
		assertThat(pausedMs, `is`(ConnectionLossRetry.PAUSES_MS.sum()))
	}

	@Test
	fun `a cancelled request is not repeated`() {
		val request = put()
		val chain = chainFor(request)
		whenever(chain.proceed(any())).thenAnswer {
			network = mobile
			whenever(call.isCanceled()).thenReturn(true)
			throw IOException("Canceled")
		}

		assertThrows(IOException::class.java) { inTest.intercept(chain) }

		verify(chain, times(1)).proceed(request)
	}

	@Test
	fun `a move the server may have carried out is not repeated`() {
		val request = Request.Builder().url("https://example.org/a").method("MOVE", null).build()
		val chain = chainFor(request)
		whenever(chain.proceed(any())).thenAnswer {
			network = mobile
			throw SocketException("Software caused connection abort")
		}

		assertThrows(IOException::class.java) { inTest.intercept(chain) }

		verify(chain, times(1)).proceed(request)
	}

	@Test
	fun `a move that failed to connect only after an earlier attempt was sent is not repeated`() {
		val request = Request.Builder().url("https://example.org/a").method("MOVE", null).build()
		val chain = chainFor(request)
		whenever(chain.proceed(any())).thenAnswer {
			network = mobile
			throw ConnectException("Failed to connect").apply { addSuppressed(SocketException("Connection reset")) }
		}

		assertThrows(IOException::class.java) { inTest.intercept(chain) }

		verify(chain, times(1)).proceed(request)
	}

	@Test
	fun `a move that never reached the server is repeated`() {
		val request = Request.Builder().url("https://example.org/a").method("MOVE", null).build()
		val response = responseTo(request)
		val chain = chainFor(request)
		whenever(chain.proceed(any())).thenAnswer {
			network = mobile
			throw ConnectException("Failed to connect")
		}.thenReturn(response)

		assertThat(inTest.intercept(chain), `is`(sameInstance(response)))
	}

	private fun put(): Request {
		return Request.Builder().url("https://example.org/a").put("content".toRequestBody()).build()
	}

	private fun chainFor(request: Request): Interceptor.Chain {
		return mock {
			on { request() } doReturn request
			on { call() } doReturn call
		}
	}

	private fun responseTo(request: Request): Response {
		return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(201).message("Created").build()
	}
}
