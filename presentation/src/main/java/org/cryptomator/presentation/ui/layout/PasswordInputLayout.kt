package org.cryptomator.presentation.ui.layout

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.material.textfield.TextInputLayout

/** The parent of every password field: a plain [TextInputLayout] gives accessibility services the typed text while the screen shows dots. */
class PasswordInputLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : TextInputLayout(context, attrs) {

	init {
		addOnEditTextAttachedListener { it.setTextInputAccessibilityDelegate(TextAsOnScreenDelegate(it)) }
	}

	private class TextAsOnScreenDelegate(private val layout: TextInputLayout) : TextInputLayout.AccessibilityDelegate(layout) {

		private val platformDelegate = View.AccessibilityDelegate()

		override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
			super.onInitializeAccessibilityNodeInfo(host, info)
			if (!layout.editText?.text.isNullOrEmpty()) {
				info.text = textOnScreen(host)
			}
		}

		private fun textOnScreen(field: View): CharSequence? {
			val platformInfo = AccessibilityNodeInfo(field)
			platformDelegate.onInitializeAccessibilityNodeInfo(field, platformInfo)
			return platformInfo.text
		}
	}
}
