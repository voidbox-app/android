package org.cryptomator.util.file

import android.content.Context
import android.net.Uri
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.util.UUID
import javax.inject.Inject

class FileCacheUtils @Inject constructor(context: Context) {

	private val cacheDir: File = context.cacheDir

	@Throws(IOException::class)
	fun read(inputStream: InputStream): String {
		BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8)).use { reader ->
			StringWriter().use { writer ->
				val buffer = CharArray(1024 * 4)
				var line: Int
				while (reader.read(buffer).also { line = it } != EOF) {
					writer.write(buffer, 0, line)
				}
				return writer.toString()
			}
		}
	}

	fun deleteTmpFile(uri: Uri) {
		uri.path?.let { File(it).delete() }
	}

	@Throws(IOException::class)
	fun tmpFile(): TmpFileBuilder {
		return TmpFileBuilder(File.createTempFile(UUID.randomUUID().toString(), ".tmp", cacheDir))
	}

	inner class TmpFileBuilder internal constructor(private val tmpFile: File) {

		private var content = ""

		fun withContent(text: String?): TmpFileBuilder {
			content = text.orEmpty()
			return this
		}

		fun empty(): TmpFileBuilder {
			content = ""
			return this
		}

		@Throws(IOException::class)
		fun create(): Uri {
			try {
				tmpFile.writeText(content)
			} catch (e: Throwable) {
				tmpFile.delete()
				throw e
			}
			return Uri.fromFile(tmpFile)
		}
	}

	companion object {

		private const val EOF = -1
	}

}
