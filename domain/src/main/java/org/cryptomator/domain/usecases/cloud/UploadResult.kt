package org.cryptomator.domain.usecases.cloud

import org.cryptomator.domain.CloudFile

/**
 * What became of the files of one upload: those that are in the cloud now and those that are not.
 */
class UploadResult(val uploaded: List<CloudFile>, val failed: List<FailedUpload>)

/**
 * @param failure why the file wasn't uploaded
 */
class FailedUpload(val fileName: String, val failure: UploadFailure)
