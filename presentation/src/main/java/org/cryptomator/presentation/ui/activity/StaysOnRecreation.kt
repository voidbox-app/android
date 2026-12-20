package org.cryptomator.presentation.ui.activity

/**
 * A dialog that may have to stay open when its screen is created anew; other dialogs are closed then.
 */
interface StaysOnRecreation {

	fun staysOnRecreation(): Boolean

}
