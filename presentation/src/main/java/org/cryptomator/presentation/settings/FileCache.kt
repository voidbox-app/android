package org.cryptomator.presentation.settings

import android.content.Context
import org.cryptomator.util.file.LruFileCacheUtil
import javax.inject.Inject

class FileCache @Inject constructor(private val context: Context) {

	fun size(): Long = LruFileCacheUtil(context).totalSize()

	fun clear() = LruFileCacheUtil(context).clear()
}
