package org.cryptomator.presentation.model.mappers

import org.cryptomator.domain.usecases.cloud.FailedUpload
import org.cryptomator.domain.usecases.cloud.UploadFailure
import org.cryptomator.presentation.model.FailedUploadModel
import org.cryptomator.presentation.model.FailureReasonModel
import org.cryptomator.presentation.model.FailureReasonModel.Kind
import org.cryptomator.presentation.model.UploadResultModel
import org.cryptomator.presentation.util.FileIcon
import org.cryptomator.presentation.util.FileUtil
import java.net.HttpURLConnection
import javax.inject.Inject

class UploadResultModelMapper @Inject constructor(private val fileUtil: FileUtil) {

	/**
	 * @param total all files of the upload; more than [uploaded] and [failed] together if some are still to be asked about
	 */
	fun toModel(uploaded: Int, total: Int, failed: List<FailedUpload>): UploadResultModel {
		return UploadResultModel(uploaded, total, failed.map {
			FailedUploadModel(it.fileName, FileIcon.fileIconFor(it.fileName, fileUtil).iconResource, reasonOf(it.failure))
		})
	}

	companion object {

		private const val HTTP_INSUFFICIENT_STORAGE = 507

		fun reasonOf(failure: UploadFailure): FailureReasonModel {
			return when (failure.kind) {
				UploadFailure.Kind.NO_NETWORK -> FailureReasonModel(Kind.NO_NETWORK)
				UploadFailure.Kind.SERVER_NOT_FOUND -> FailureReasonModel(Kind.SERVER_NOT_FOUND)
				UploadFailure.Kind.SERVER_TIMEOUT -> FailureReasonModel(Kind.SERVER_TIMEOUT)
				UploadFailure.Kind.SERVER_REFUSED -> refusedWith(failure.statusCode)
				UploadFailure.Kind.ALREADY_EXISTS -> FailureReasonModel(Kind.ALREADY_EXISTS)
				// no text of their own, the generic one is shown
				UploadFailure.Kind.SERVER_NOT_REACHED, UploadFailure.Kind.CONNECTION_BROKE, UploadFailure.Kind.OTHER -> FailureReasonModel(Kind.UNKNOWN)
			}
		}

		private fun refusedWith(status: Int): FailureReasonModel {
			return when (status) {
				HttpURLConnection.HTTP_ENTITY_TOO_LARGE -> FailureReasonModel(Kind.FILE_TOO_LARGE)
				HTTP_INSUFFICIENT_STORAGE -> FailureReasonModel(Kind.NO_SPACE_ON_SERVER)
				HttpURLConnection.HTTP_CLIENT_TIMEOUT -> FailureReasonModel(Kind.SERVER_TIMEOUT)
				else -> FailureReasonModel(Kind.SERVER_REFUSED, status)
			}
		}
	}
}
