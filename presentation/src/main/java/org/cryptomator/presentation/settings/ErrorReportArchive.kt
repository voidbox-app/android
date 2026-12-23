package org.cryptomator.presentation.settings

import android.content.Context
import org.cryptomator.presentation.logging.Logfiles
import org.cryptomator.util.SharedPreferencesHandler
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject

class ErrorReportArchive @Inject constructor(private val context: Context, private val preferences: SharedPreferencesHandler) {

	/** Null when there is no log file; nothing is created then. */
	@Throws(IOException::class)
	fun create(): File? {
		val logfiles = Logfiles.existingLogfiles(context)
		if (logfiles.isEmpty()) {
			return null
		}
		val archive = prepareTarget()
		try {
			ZipOutputStream(FileOutputStream(archive)).use { zip ->
				logfiles.forEach { addLogfile(zip, it) }
			}
			if (!preferences.debugMode()) {
				throw IOException("Debug mode was turned off")
			}
		} catch (e: IOException) {
			archive.delete()
			throw e
		}
		return archive
	}

	private fun prepareTarget(): File {
		val logsDir = Logfiles.logsDir(context)
		if (!logsDir.exists() && !logsDir.mkdirs()) {
			throw IOException("Failed to create logs directory")
		}
		return File(logsDir, "logs.zip").also { it.delete() }
	}

	private fun addLogfile(zip: ZipOutputStream, logfile: File) {
		val entry = ZipEntry(logfile.name)
		entry.time = logfile.lastModified()
		zip.putNextEntry(entry)
		logfile.inputStream().use { it.copyTo(zip) }
	}
}
