package org.cryptomator.domain.usecases.cloud

import org.cryptomator.domain.exception.CloudNodeAlreadyExistsException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.NetworkConnectionException
import org.cryptomator.domain.exception.NoNetworkException
import org.cryptomator.domain.exception.ServerRefusedException
import org.cryptomator.domain.exception.authentication.WebDavServerNotFoundException
import org.cryptomator.domain.usecases.cloud.UploadFailure.Kind
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class UploadFailureTest {

	@Test
	fun `a refusal keeps the status the server answered with`() {
		assertThat(UploadFailure.of(ServerRefusedException(413)), `is`(UploadFailure(Kind.SERVER_REFUSED, 413)))
		assertThat(UploadFailure.of(FatalBackendException(ServerRefusedException(503))), `is`(UploadFailure(Kind.SERVER_REFUSED, 503)))
	}

	@Test
	fun `a missing network is told apart from a server that is not found, not reached or does not answer in time`() {
		assertThat(kindOf(NoNetworkException()), `is`(Kind.NO_NETWORK))
		assertThat(kindOf(FatalBackendException(NoNetworkException())), `is`(Kind.NO_NETWORK))
		assertThat(kindOf(NoNetworkException(FatalBackendException(ConnectException()))), `is`(Kind.NO_NETWORK))
		assertThat(kindOf(NoNetworkException(NetworkConnectionException(SocketTimeoutException()))), `is`(Kind.NO_NETWORK))
		assertThat(kindOf(NoNetworkException(NetworkConnectionException(IllegalStateException(UnknownHostException())))), `is`(Kind.NO_NETWORK))
		assertThat(kindOf(NetworkConnectionException(SocketTimeoutException())), `is`(Kind.SERVER_TIMEOUT))
		assertThat(kindOf(WebDavServerNotFoundException(mock())), `is`(Kind.SERVER_NOT_FOUND))
		assertThat(kindOf(NetworkConnectionException(IllegalStateException(UnknownHostException()))), `is`(Kind.SERVER_NOT_FOUND))
		assertThat(kindOf(FatalBackendException(ConnectException())), `is`(Kind.SERVER_NOT_REACHED))
		assertThat(kindOf(NetworkConnectionException(IOException(NoRouteToHostException()))), `is`(Kind.SERVER_NOT_REACHED))
	}

	@Test
	fun `a connection that broke while the file was sent is recognised as both clouds report it`() {
		// WebDAV
		assertThat(kindOf(FatalBackendException(SocketException("Software caused connection abort"))), `is`(Kind.CONNECTION_BROKE))
		assertThat(kindOf(FatalBackendException(SSLException("Read error"))), `is`(Kind.CONNECTION_BROKE))
		assertThat(kindOf(FatalBackendException(IOException("unexpected end of stream", EOFException()))), `is`(Kind.CONNECTION_BROKE))
		// S3, as minio passes on the failure kept by KeepsFailureForMinio
		assertThat(kindOf(NetworkConnectionException(IllegalStateException(SocketException("Connection reset")))), `is`(Kind.CONNECTION_BROKE))
	}

	@Test
	fun `a file that could not be read on the device did not fail because of the connection`() {
		assertThat(kindOf(FatalBackendException(FileNotFoundException())), `is`(Kind.OTHER))
		assertThat(kindOf(FatalBackendException(IOException("read failed: EIO"))), `is`(Kind.OTHER))
		assertThat(kindOf(NetworkConnectionException(IOException(FileNotFoundException()))), `is`(Kind.OTHER))
	}

	@Test
	fun `a file that already exists is recognised`() {
		assertThat(kindOf(CloudNodeAlreadyExistsException("a")), `is`(Kind.ALREADY_EXISTS))
	}

	private fun kindOf(e: Throwable) = UploadFailure.of(e).kind
}
