package org.cryptomator.presentation.logging

import android.content.Context
import org.cryptomator.util.SharedPreferencesHandler
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Collections
import java.util.IdentityHashMap
import timber.log.Timber

/**
 * Writes the log file, and only while debug mode is on. With debug mode off nothing is logged, the logs directory is not
 * created, and whatever is in it is deleted: when debug mode is turned off and whenever the app starts with it off.
 */
class ReleaseLogger internal constructor(private val logsDir: File, debugMode: Boolean) : Timber.Tree() {

	constructor(context: Context) : this(Logfiles.logsDir(context), SharedPreferencesHandler(context).debugMode())

	private val priorityNames = charArrayOf( //
		'?',  //
		'?',  //
		'V',  //
		'D',  //
		'I',  //
		'W',  //
		'E',  //
		'A' //
	)

	// guards rotator and the files: a thread that passed isLoggable just before debug mode was turned off must not
	// write after the files were deleted
	private val lock = Any()

	@Volatile
	private var debugMode: Boolean = debugMode

	private var rotator: LogRotator? = null

	override fun isLoggable(tag: String?, priority: Int): Boolean {
		return debugMode
	}

	override fun log(priority: Int, tag: String?, message: String, throwable: Throwable?) {
		val text = if (throwable == null) message else messageWithoutTrace(message, throwable)
		val line = StringBuilder()
		line //
			.append(priorityNames[validPriority(priority)]).append('\t') //
			.append(FormattedTime.now()).append('\t') //
			.append(tag ?: "App").append('\t') //
			.append(text)
		if (throwable != null) {
			if (text.isNotEmpty()) {
				line.append('\n')
			}
			appendTraceWithoutMessages(line, throwable)
			line.append("\nErrorCode: ").append(GeneratedErrorCode.of(throwable))
		}
		synchronized(lock) {
			if (!debugMode) {
				return
			}
			try {
				val current = rotator ?: LogRotator(logsDir).also { rotator = it }
				current.log(line.toString())
			} catch (e: IllegalStateException) {
				// the logs directory or a log file could not be created or rotated: the line is dropped rather than
				// failing the code that logs it
			}
		}
	}

	// Own workaround: before log() is called, Timber appends the stack trace with the message of every exception in the
	// cause chain, and its trace printing is private. Exception messages can hold decrypted file names, so the trace is
	// printed again the way Timber prints it and cut off; when the end does not match, the whole text is dropped.
	private fun messageWithoutTrace(message: String, throwable: Throwable): String {
		val trace = StringWriter(256).also { writer ->
			PrintWriter(writer, false).also { throwable.printStackTrace(it) }.flush()
		}.toString()
		return if (message.endsWith("\n" + trace)) {
			message.substring(0, message.length - trace.length - 1)
		} else {
			""
		}
	}

	// class names and frames of the cause chain, never a message
	private fun appendTraceWithoutMessages(line: StringBuilder, throwable: Throwable) {
		val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
		var current: Throwable? = throwable
		while (current != null && seen.add(current)) {
			if (current !== throwable) {
				line.append("\nCaused by: ")
			}
			line.append(current.javaClass.name)
			current.stackTrace.forEach { line.append("\n\tat ").append(it) }
			current = current.cause
		}
	}

	private fun validPriority(priority: Int): Int {
		return if (priority in 1..7) {
			priority
		} else 0
	}

	internal fun setDebugMode(enabled: Boolean) {
		synchronized(lock) {
			debugMode = enabled
			if (!enabled) {
				rotator?.close()
				rotator = null
				Logfiles.deleteAll(logsDir)
			}
		}
		if (enabled) {
			Timber.tag("Logging").i("Debug mode enabled")
		}
	}

	companion object {

		@Volatile
		private var instance: ReleaseLogger? = null

		fun updateDebugMode(debugMode: Boolean) {
			instance?.setDebugMode(debugMode)
		}
	}

	init {
		if (!debugMode) {
			Logfiles.deleteAll(logsDir)
		}
		instance = this
	}
}
