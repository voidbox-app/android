package org.cryptomator.presentation.ui.layout

import android.app.Activity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.annotation.IdRes
import androidx.annotation.LayoutRes
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.cryptomator.presentation.R
import org.cryptomator.presentation.ui.activity.LicensesActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import com.google.android.material.R as MaterialR

@RunWith(Parameterized::class)
class PasswordFieldAccessibilityTest(private val screen: Screen) {

	private val instrumentation = InstrumentationRegistry.getInstrumentation()

	@Test
	fun testHiddenPasswordIsNeitherReadNorFoundByText() {
		ActivityScenario.launch(LicensesActivity::class.java).use { scenario ->
			scenario.onActivity { showFilledScreen(it) }
			waitForField(screen.passwordFields.first())

			screen.passwordFields.forEach { assertHidden(it) }

			if (screen.plainField != null) {
				assertShown(screen.plainField, PLAIN_MARKER, PLAIN_MARKER_PART)
			} else {
				scenario.onActivity { activity -> screen.passwordFields.forEach { pressEye(activity, it) } }
				screen.passwordFields.forEach { assertShown(it, PASSWORD_MARKER, PASSWORD_MARKER_PART) }
				scenario.onActivity { activity -> screen.passwordFields.forEach { pressEye(activity, it) } }
				screen.passwordFields.forEach { assertHidden(it) }
			}
		}
	}

	private fun showFilledScreen(activity: Activity) {
		activity.setContentView(screen.layout)
		screen.passwordFields.forEach { activity.findViewById<TextView>(it).text = PASSWORD_MARKER }
		screen.plainField?.let { activity.findViewById<TextView>(it).text = PLAIN_MARKER }
	}

	private fun pressEye(activity: Activity, @IdRes field: Int) {
		val layout = generateSequence(activity.findViewById<View>(field).parent) { it.parent }.filterIsInstance<PasswordInputLayout>().first()
		layout.findViewById<View>(MaterialR.id.text_input_end_icon).performClick()
	}

	private fun waitForField(@IdRes field: Int) {
		assertTrue(UiDevice.getInstance(instrumentation).wait(Until.hasObject(By.res(resourceName(field))), TIMEOUT_MILLIS))
	}

	private fun assertHidden(@IdRes field: Int) {
		val node = nodeOf(field)
		assertEquals(resourceName(field), DOT.repeat(PASSWORD_MARKER.length), node.text.toString())
		assertFalse("${resourceName(field)} found from the window root", node in windowRoot().findAccessibilityNodeInfosByText(PASSWORD_MARKER_PART))
		assertFalse("${resourceName(field)} found from its own node", node in node.findAccessibilityNodeInfosByText(PASSWORD_MARKER_PART))
	}

	private fun assertShown(@IdRes field: Int, marker: String, markerPart: String) {
		val node = nodeOf(field)
		assertEquals(resourceName(field), marker, node.text.toString())
		assertTrue("${resourceName(field)} not found from the window root", node in windowRoot().findAccessibilityNodeInfosByText(markerPart))
		assertTrue("${resourceName(field)} not found from its own node", node in node.findAccessibilityNodeInfosByText(markerPart))
	}

	private fun nodeOf(@IdRes field: Int): AccessibilityNodeInfo = windowRoot().findAccessibilityNodeInfosByViewId(resourceName(field)).single()

	private fun windowRoot(): AccessibilityNodeInfo = instrumentation.uiAutomation.rootInActiveWindow

	private fun resourceName(@IdRes id: Int): String = instrumentation.targetContext.resources.getResourceName(id)

	class Screen(private val name: String, @LayoutRes val layout: Int, val passwordFields: List<Int>, @IdRes val plainField: Int? = null) {

		override fun toString() = name
	}

	companion object {

		private const val PASSWORD_MARKER = "Marker-Alpha-17"
		private const val PASSWORD_MARKER_PART = "ARKER-aLPHA"
		private const val PLAIN_MARKER = "Neighbour-Beta-42"
		private const val PLAIN_MARKER_PART = "EIGHBOUR-bETA"
		private const val DOT = "\u2022"
		private const val TIMEOUT_MILLIS = 10_000L

		@JvmStatic
		@Parameterized.Parameters(name = "{0}")
		fun screens() = listOf(
			Screen("dialog_enter_password", R.layout.dialog_enter_password, listOf(R.id.et_password)),
			Screen("dialog_change_password", R.layout.dialog_change_password, listOf(R.id.et_old_password, R.id.et_new_password, R.id.et_new_retype_password)),
			Screen("fragment_set_password", R.layout.fragment_set_password, listOf(R.id.password_edit_text, R.id.password_retyped_edit_text)),
			Screen("fragment_setup_webdav", R.layout.fragment_setup_webdav, listOf(R.id.password_edit_text), plainField = R.id.user_name_edit_text),
			Screen("fragment_setup_s3", R.layout.fragment_setup_s3, listOf(R.id.access_key_edit_text, R.id.secret_key_edit_text), plainField = R.id.display_name_edit_text)
		)
	}
}
