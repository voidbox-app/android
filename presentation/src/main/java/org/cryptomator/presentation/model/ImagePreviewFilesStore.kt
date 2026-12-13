package org.cryptomator.presentation.model

/** The images of the file browser's list, in its order, and the one the viewer opens on. */
data class ImagePreviewFilesStore(
	val cloudFileModels: List<CloudFileModel>,
	val index: Int
)
