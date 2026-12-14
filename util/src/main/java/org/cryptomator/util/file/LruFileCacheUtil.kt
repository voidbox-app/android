package org.cryptomator.util.file

import android.content.Context
import com.tomclaw.cache.DiskLruCache
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import timber.log.Timber

class LruFileCacheUtil(context: Context) {

	private val parent: File = context.cacheDir

	enum class Cache {
		DROPBOX, WEBDAV, PCLOUD, S3, MICROSOFT_GRAPH, GOOGLE_DRIVE
	}

	fun resolve(cache: Cache?): File {
		return when (cache) {
			Cache.DROPBOX -> File(parent, "LruCacheDropbox")
			Cache.WEBDAV -> File(parent, "LruCacheWebdav")
			Cache.PCLOUD -> File(parent, "LruCachePCloud")
			Cache.S3 -> File(parent, "LruCacheS3")
			Cache.MICROSOFT_GRAPH -> File(parent, "LruCacheOneDrive")
			Cache.GOOGLE_DRIVE -> File(parent, "LruCacheGoogleDrive")
			else -> throw IllegalStateException()
		}
	}

	fun totalSize(): Long {
		return Cache.values()
			.map { size(resolve(it)) }
			.sum()
	}

	private fun size(cacheFolder: File): Long {
		var sum: Long = 0
		try {
			sum = Files //
				.walk(cacheFolder.toPath()) //
				.map { path: Path -> path.toFile() } //
				.filter { node: File -> node.isFile } //
				.mapToLong { file: File -> file.length() } //
				.sum()
		} catch (e: IOException) {
			if (e !is NoSuchFileException) {
				Timber.tag("LruFileCacheUtil").e(e, "Failed to delete preview image")
			}
		}
		return sum
	}

	fun clear() {
		Cache.values().forEach { cache ->
			try {
				Files.walk(resolve(cache).toPath()) //
					.map { obj: Path -> obj.toFile() } //
					.sorted(Comparator.reverseOrder()) //
					.forEach { obj: File -> obj.delete() }
			} catch (e: IOException) {
				if (e !is NoSuchFileException) {
					Timber.tag("LruFileCacheUtil").e(e, "Failed to delete preview image")
				}
			}
		}
	}

	companion object {

		@JvmStatic
		@Throws(IOException::class)
		fun retrieveFromLruCache(cacheFile: File, data: OutputStream) {
			Files.copy(cacheFile.absoluteFile.toPath(), data)
		}

		@JvmStatic
		@Throws(IOException::class)
		fun storeToLruCache(diskLruCache: DiskLruCache, cacheKey: String?, encryptedTmpFile: File) {
			val storedCacheFile = diskLruCache.put(cacheKey, encryptedTmpFile)
			Files.copy(storedCacheFile.toPath(), encryptedTmpFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
		}
	}

}
