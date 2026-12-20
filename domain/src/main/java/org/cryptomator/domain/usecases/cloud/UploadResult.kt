package org.cryptomator.domain.usecases.cloud

import org.cryptomator.domain.CloudFile

class UploadResult(val uploaded: List<CloudFile>, val failed: List<FailedUpload>)

class FailedUpload(val fileName: String, val failure: UploadFailure)
