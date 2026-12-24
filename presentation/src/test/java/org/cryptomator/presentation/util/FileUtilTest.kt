package org.cryptomator.presentation.util

import android.content.Context
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import java.io.File

class FileUtilTest {

	@TempDir
	lateinit var cache: File

	@Test
	fun cleanupDeletesThumbnailsOfEarlierVersions() {
		val context = mock<Context> { on { cacheDir } doReturn cache }
		val earlier = File(cache, "thumbnails/1/0a1b").also { it.parentFile!!.mkdirs() }.also { it.writeText("x") }
		val current = File(cache, "vault-thumbnails/1/name").also { it.parentFile!!.mkdirs() }.also { it.writeText("x") }

		FileUtil(context, mock()).cleanup()

		assertFalse(File(cache, "thumbnails").exists())
		assertFalse(earlier.exists())
		assertTrue(current.exists())
	}

	@Test
	fun cleanupDeletesFreshDecryptedCopiesAndNoOtherFreshFile() {
		val context = mock<Context> { on { cacheDir } doReturn cache }
		val files = listOf("decrypted/notes.txt", "decrypted/autoUploadImageFileNames", "logs/0.txt", "0a1b.tmp").map { File(cache, it) }
		files.forEach { it.parentFile!!.mkdirs() }
		files.forEach { it.writeText("x") }

		FileUtil(context, mock()).cleanup()

		assertEquals(files.drop(1), files.filter { it.exists() })
	}
}
