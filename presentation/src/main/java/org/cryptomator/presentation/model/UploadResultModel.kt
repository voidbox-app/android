package org.cryptomator.presentation.model

import java.io.Serializable

/**
 * The outcome of an upload in which some files failed.
 *
 * @param uploaded the number of files that are in the cloud now
 * @param total the number of files the upload was started with
 */
class UploadResultModel(val uploaded: Int, val total: Int, val failed: List<FailedUploadModel>) : Serializable {

	/**
	 * The failed files by reason, the reason with the most files first.
	 */
	fun failedByReason(): List<Pair<FailureReasonModel, List<FailedUploadModel>>> {
		return failed.groupBy { it.reason }.toList().sortedByDescending { it.second.size }
	}
}

class FailedUploadModel(val fileName: String, val iconResource: Int, val reason: FailureReasonModel) : Serializable
