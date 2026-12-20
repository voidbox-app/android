package org.cryptomator.presentation.ui.layout

class ConfirmBeforeDanger(private val dangerousValue: Boolean) {

	fun isDangerous(value: Boolean): Boolean = value == dangerousValue

	fun request(newValue: Boolean, askToConfirm: () -> Unit, store: (Boolean) -> Unit) {
		if (isDangerous(newValue)) {
			askToConfirm()
		} else {
			store(newValue)
		}
	}

	fun confirm(store: (Boolean) -> Unit) {
		store(dangerousValue)
	}
}
