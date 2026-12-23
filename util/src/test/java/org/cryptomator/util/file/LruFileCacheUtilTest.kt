package org.cryptomator.util.file

import android.content.Context
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import java.io.File

class LruFileCacheUtilTest {

	@Test
	fun `files of all caches are counted and cleared`(@TempDir cacheDir: File) {
		val context: Context = mock { on { this.cacheDir } doReturn cacheDir }
		val inTest = LruFileCacheUtil(context)
		val webDavFile = File(inTest.resolve(LruFileCacheUtil.Cache.WEBDAV), "entry")
		val s3File = File(inTest.resolve(LruFileCacheUtil.Cache.S3), "folder/entry")
		listOf(webDavFile to 3, s3File to 4).forEach { (file, size) ->
			file.parentFile!!.mkdirs()
			file.writeBytes(ByteArray(size))
		}

		assertEquals(7, inTest.totalSize())

		inTest.clear()

		assertFalse(webDavFile.exists())
		assertFalse(s3File.exists())
		assertEquals(0, inTest.totalSize())
	}
}
