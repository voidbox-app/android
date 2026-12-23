package org.cryptomator.presentation.model

/** The images of the file browser's list, in its order, and the one the viewer opens on. */
class ImagePreviewFilesStore(
	val cloudFileModels: List<CloudFileModel>,
	val index: Int
) {

	// kept here, not in the ViewModel: Android may destroy a stopped viewer and create it again, and a lock must erase these with the list
	var deletedImages: Set<Int> = emptySet()
	var pendingRemoval: Int? = null
	var awaitedExport: Int? = null
}
