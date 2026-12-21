package org.cryptomator.domain.usecases.cloud

import android.content.Context
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.CloudNode
import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.MissingCryptorException
import org.cryptomator.domain.exception.NoNetworkException
import org.cryptomator.domain.exception.ServerRefusedException
import org.cryptomator.domain.exception.authentication.WebDavServerNotFoundException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.cryptomator.domain.repository.CloudContentRepository
import org.cryptomator.domain.usecases.ProgressAware
import org.cryptomator.util.Optional
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.same
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.SocketException
import java.util.Date

class UploadFilesBatchTest {

	private val context: Context = mock()
	private val cloudContentRepository: CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile> = mock()
	private val parent: CloudFolder = mock()
	private val progressAware: ProgressAware<UploadState> = mock()

	private val targets = listOf("a", "b", "c").associateWith { mock<CloudFile>() }
	private val results = listOf("a", "b", "c").associateWith { mock<CloudFile>() }

	private val inTest = UploadFiles(context, cloudContentRepository, parent, targets.keys.map { name ->
		UploadFile.Builder().withFileName(name).withDataSource(dataSource()).thatIsReplacing(false).build()
	})

	init {
		targets.forEach { (name, target) ->
			whenever(cloudContentRepository.file(parent, name, SIZE)).thenReturn(target)
			uploading(name) doReturn results.getValue(name)
		}
	}

	@Test
	fun `the files after a failed one are uploaded and the failed one is reported`() {
		val failure = ServerRefusedException(413)
		uploading("b") doThrow failure

		val result = inTest.execute(progressAware)

		assertThat(result.uploaded, `is`(listOf(results.getValue("a"), results.getValue("c"))))
		assertThat(result.failed.map { it.fileName }, `is`(listOf("b")))
		assertThat(result.failed[0].failure, `is`(UploadFailure(UploadFailure.Kind.SERVER_REFUSED, 413)))
	}

	@Test
	fun `without a network connection the remaining files are reported and not sent`() {
		uploading("b") doThrow NoNetworkException()

		val result = inTest.execute(progressAware)

		assertThat(result.uploaded, `is`(listOf(results.getValue("a"))))
		assertThat(result.failed.map { it.fileName }, `is`(listOf("b", "c")))
		verify(cloudContentRepository, never()).write(same(targets.getValue("c")), any(), any(), any(), any())
	}

	@Test
	fun `a server that is not found is not asked for the remaining files`() {
		uploading("a") doThrow WebDavServerNotFoundException(mock())

		val result = inTest.execute(progressAware)

		assertThat(result.failed.map { it.fileName }, `is`(listOf("a", "b", "c")))
		verify(cloudContentRepository, never()).write(same(targets.getValue("b")), any(), any(), any(), any())
	}

	@Test
	fun `the file in work when the network was lost is reported with the files after it`() {
		uploading("a") doThrow FatalBackendException(SocketException("Software caused connection abort"))
		uploading("b") doThrow NoNetworkException()

		val result = inTest.execute(progressAware)

		assertThat(result.failed.map { it.fileName }, `is`(listOf("a", "b", "c")))
		assertThat(result.failed.map { it.failure }.distinct(), `is`(listOf(UploadFailure(UploadFailure.Kind.NO_NETWORK))))
	}

	@Test
	fun `a file the server refused keeps its reason when the network is lost after it`() {
		uploading("a") doThrow ServerRefusedException(413)
		uploading("b") doThrow NoNetworkException()

		val result = inTest.execute(progressAware)

		assertThat(result.failed[0].failure, `is`(UploadFailure(UploadFailure.Kind.SERVER_REFUSED, 413)))
		assertThat(result.failed.map { it.fileName }, `is`(listOf("a", "b", "c")))
	}

	@Test
	fun `a lost sign-in ends the upload`() {
		uploading("b") doThrow WrongCredentialsException(mock())

		assertThrows(WrongCredentialsException::class.java) { inTest.execute(progressAware) }

		verify(cloudContentRepository, never()).write(same(targets.getValue("c")), any(), any(), any(), any())
	}

	@Test
	fun `the failure of the only file is thrown`() {
		val single = UploadFiles(context, cloudContentRepository, parent, listOf(UploadFile.Builder().withFileName("a").withDataSource(dataSource()).thatIsReplacing(false).build()))
		uploading("a") doThrow ServerRefusedException(413)

		assertThrows(ServerRefusedException::class.java) { single.execute(progressAware) }
	}

	@Test
	fun `a locked vault ends the upload`() {
		uploading("b") doThrow MissingCryptorException()

		assertThrows(MissingCryptorException::class.java) { inTest.execute(progressAware) }

		verify(cloudContentRepository, never()).write(same(targets.getValue("c")), any(), any(), any(), any())
	}

	@Test
	fun `a cancel ends the upload`() {
		uploading("b") doAnswer {
			inTest.onCancel()
			throw FatalBackendException("Canceled")
		}

		assertThrows(CancellationException::class.java) { inTest.execute(progressAware) }

		verify(cloudContentRepository, never()).write(same(targets.getValue("c")), any(), any(), any(), any())
	}

	private fun uploading(name: String) = whenever(cloudContentRepository.write(same(targets.getValue(name)), any(), same(progressAware), eq(false), eq(SIZE)))

	private fun dataSource(): DataSource {
		return object : DataSource {
			override fun size(context: Context): Long = SIZE

			override fun open(context: Context): InputStream = ByteArrayInputStream(ByteArray(SIZE.toInt()))

			override fun decorate(delegate: DataSource): DataSource = delegate

			override fun modifiedDate(context: Context): Optional<Date> = Optional.of(Date())

			override fun close() {
				// nothing to close
			}
		}
	}

	companion object {

		private const val SIZE = 3L
	}
}
