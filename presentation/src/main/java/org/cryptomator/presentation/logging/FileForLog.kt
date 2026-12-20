package org.cryptomator.presentation.logging

import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.util.FileIcon
import org.cryptomator.presentation.util.FileUtil

/** How a log message names a vault file: by its extension and size, never by its name. */
fun CloudFileModel.forLog(): String = describeFileForLog(name, icon != FileIcon.UNKNOWN, size)

internal fun describeFileForLog(name: String, knownType: Boolean, size: Long?): String {
	// an extension the app does not recognise can be a part of the name itself
	val extension = if (knownType) FileUtil.getExtension(name)?.takeIf { it.isNotEmpty() }?.lowercase() else null
	val type = extension?.let { "a .$it file" } ?: "a file of an unknown type"
	return if (size != null) "$type of $size bytes" else type
}
