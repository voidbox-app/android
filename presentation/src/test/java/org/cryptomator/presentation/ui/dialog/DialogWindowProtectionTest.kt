package org.cryptomator.presentation.ui.dialog

import android.view.View
import android.view.Window
import android.view.WindowManager
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class DialogWindowProtectionTest {

	@Test
	fun testSecureScreenOnInReleaseBuildSetsFlag() {
		val window = mock<Window>()

		DialogWindowProtection.applySecureScreenFlag(window, secureScreen = true, debugBuild = false)

		verify(window).setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
		verify(window, never()).clearFlags(any())
	}

	@Test
	fun testSecureScreenOnInDebugBuildClearsFlag() {
		val window = mock<Window>()

		DialogWindowProtection.applySecureScreenFlag(window, secureScreen = true, debugBuild = true)

		verify(window).clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
		verify(window, never()).setFlags(any(), any())
	}

	@Test
	fun testSecureScreenOffClearsFlag() {
		val window = mock<Window>()

		DialogWindowProtection.applySecureScreenFlag(window, secureScreen = false, debugBuild = false)

		verify(window).clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
		verify(window, never()).setFlags(any(), any())
	}

	@Test
	fun testMissingWindowIsIgnored() {
		DialogWindowProtection.applySecureScreenFlag(null, secureScreen = true, debugBuild = false)
		DialogWindowProtection.filterTouchesWhenObscured(null, true)
	}

	@Test
	fun testObscuredTouchFilterFollowsSetting() {
		val decorView = mock<View>()
		val window = mock<Window>()
		whenever(window.decorView).thenReturn(decorView)

		DialogWindowProtection.filterTouchesWhenObscured(window, true)
		verify(decorView).filterTouchesWhenObscured = true

		DialogWindowProtection.filterTouchesWhenObscured(window, false)
		verify(decorView).filterTouchesWhenObscured = false
	}
}
