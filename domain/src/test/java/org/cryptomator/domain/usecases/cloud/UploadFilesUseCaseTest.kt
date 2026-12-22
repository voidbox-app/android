package org.cryptomator.domain.usecases.cloud

import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.CloudNode
import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.repository.CloudContentRepository
import org.cryptomator.domain.usecases.CancelSignal
import org.cryptomator.domain.usecases.ProgressAware
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.same
import org.mockito.kotlin.whenever

class UploadFilesUseCaseTest {

	private val repository: CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile> = mock()
	private val parent: CloudFolder = mock()
	private val inTest = UploadFilesUseCase(mock(), mock(), mock(), repository)

	@Test
	fun `overlapping runs upload their own files and a cancel reaches only its own run`() {
		val outerSignal = TestSignal()
		val innerUploaded = mock<CloudFile>()
		var innerResult: UploadResult? = null
		uploading("inner") doAnswer {
			outerSignal.cancel()
			innerUploaded
		}
		uploading("outer") doAnswer {
			innerResult = execute("inner", TestSignal())
			throw FatalBackendException("stopped")
		}

		assertThrows(CancellationException::class.java) { execute("outer", outerSignal) }

		assertEquals(listOf(innerUploaded), innerResult?.uploaded)
	}

	private fun execute(name: String, signal: CancelSignal): UploadResult {
		val dataSource = mock<DataSource> { on { size(any()) } doReturn 3L }
		val file = UploadFile.anUploadFile().withFileName(name).withDataSource(dataSource).thatIsReplacing(true).build()
		return inTest.withParent(parent).andFiles(listOf(file)).execute(ProgressAware.NO_OP_PROGRESS_AWARE_UPLOAD, signal)
	}

	private fun uploading(name: String) = mock<CloudFile>().let { target ->
		whenever(repository.file(eq(parent), eq(name), anyOrNull())).thenReturn(target)
		whenever(repository.write(same(target), any(), any(), any(), any()))
	}

	private class TestSignal : CancelSignal {

		private val actions = mutableListOf<Runnable>()
		private var cancelled = false

		override fun isCancelled() = cancelled

		override fun onCancel(action: Runnable) {
			actions += action
		}

		fun cancel() {
			cancelled = true
			actions.forEach(Runnable::run)
		}
	}
}
