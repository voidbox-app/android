package org.cryptomator.presentation.model

import java.io.Serializable

class UploadResultModel(val uploaded: Int, val total: Int, val failed: List<FailedUploadModel>) : Serializable {

	fun failedByReason(): List<Pair<FailureReasonModel, List<FailedUploadModel>>> {
		return failed.groupBy { it.reason }.toList().sortedByDescending { it.second.size }
	}
}

class FailedUploadModel(val fileName: String, val iconResource: Int, val reason: FailureReasonModel) : Serializable
