package org.cryptomator.presentation.logging

import android.content.Context
import org.cryptomator.util.SharedPreferencesHandler
import java.io.File
import java.util.function.Consumer
import timber.log.Timber

class ReleaseLogger internal constructor(private val logsDir: File, debugMode: Boolean) : Timber.Tree() {

	constructor(context: Context) : this(Logfiles.logsDir(context), SharedPreferencesHandler(context))

	private constructor(logsDir: File, preferences: SharedPreferencesHandler) : this(logsDir, preferences.debugMode()) {
		this.preferences = preferences
		preferences.addDebugModeChangedListener(onDebugModeChanged)
	}

	// the preferences hold both weakly
	private var preferences: SharedPreferencesHandler? = null
	private val onDebugModeChanged = Consumer<Boolean> { setDebugMode(it) }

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

	// a thread that passed isLoggable before debug mode was turned off must not write after the deletion
	private val lock = Any()

	@Volatile
	private var debugMode: Boolean = debugMode

	private var rotator: LogRotator? = null

	override fun isLoggable(tag: String?, priority: Int): Boolean {
		return debugMode
	}

	override fun log(priority: Int, tag: String?, message: String, throwable: Throwable?) {
		val line = StringBuilder()
		line //
			.append(priorityNames[validPriority(priority)]).append('\t') //
			.append(FormattedTime.now()).append('\t') //
			.append(tag ?: "App").append('\t') //
			.append(message)
		if (throwable != null) {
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
				// dropped rather than failing the caller
			}
		}
	}

	private fun validPriority(priority: Int): Int {
		return if (priority in 1..7) {
			priority
		} else 0
	}

	internal fun setDebugMode(enabled: Boolean) {
		synchronized(lock) {
			if (debugMode == enabled) {
				return
			}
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

	init {
		if (!debugMode) {
			Logfiles.deleteAll(logsDir)
		}
	}
}
