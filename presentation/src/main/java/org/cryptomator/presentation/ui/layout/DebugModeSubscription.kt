package org.cryptomator.presentation.ui.layout

import org.cryptomator.util.SharedPreferencesHandler
import java.util.function.Consumer

class DebugModeSubscription(private val preferences: SharedPreferencesHandler, private val onChange: (Boolean) -> Unit) {

	// the preferences hold it weakly, this object keeps it
	private val listener = Consumer<Boolean> { onChange(it) }

	fun start() {
		preferences.addDebugModeChangedListener(listener)
	}

	fun stop() {
		preferences.removeDebugModeChangedListener(listener)
	}
}
