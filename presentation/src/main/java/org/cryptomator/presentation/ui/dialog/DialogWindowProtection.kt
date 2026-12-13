package org.cryptomator.presentation.ui.dialog

import android.content.Context
import android.view.Window
import android.view.WindowManager
import org.cryptomator.presentation.BuildConfig
import org.cryptomator.util.SharedPreferencesHandler

object DialogWindowProtection {

	fun protect(dialog: android.app.Dialog, context: Context): android.app.Dialog {
		val sharedPreferencesHandler = SharedPreferencesHandler(context)
		applySecureScreenFlag(dialog.window, sharedPreferencesHandler.secureScreen())
		filterTouchesWhenObscured(dialog.window, sharedPreferencesHandler.disableAppWhenObscured())
		return dialog
	}

	fun applySecureScreenFlag(window: Window?, secureScreen: Boolean, debugBuild: Boolean = BuildConfig.DEBUG) {
		if (secureScreen && !debugBuild) {
			window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
		} else {
			window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
		}
	}

	fun filterTouchesWhenObscured(window: Window?, filter: Boolean) {
		window?.decorView?.filterTouchesWhenObscured = filter
	}
}
