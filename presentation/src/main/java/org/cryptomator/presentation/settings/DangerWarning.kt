package org.cryptomator.presentation.settings

import androidx.annotation.StringRes
import org.cryptomator.presentation.R
import org.cryptomator.util.SharedPreferencesHandler

enum class DangerWarning(val preferenceKey: String, @StringRes val title: Int, @StringRes val message: Int, @StringRes val confirmButton: Int) {

	SECURE_SCREEN(
		SharedPreferencesHandler.SECURE_SCREEN,
		R.string.dialog_secure_screen_warning_title,
		R.string.dialog_disable_secure_screen_disclaimer_hint,
		R.string.dialog_protection_turn_off
	),
	APP_OBSCURED(
		SharedPreferencesHandler.DISABLE_APP_WHEN_OBSCURED,
		R.string.dialog_app_obscured_warning_title,
		R.string.dialog_disable_app_obscured_disclaimer_hint,
		R.string.dialog_protection_turn_off
	),
	DEBUG_MODE(
		SharedPreferencesHandler.DEBUG_MODE,
		R.string.dialog_debug_mode_warning_title,
		R.string.dialog_debug_mode_warning_message,
		R.string.dialog_debug_mode_turn_on
	)
}
