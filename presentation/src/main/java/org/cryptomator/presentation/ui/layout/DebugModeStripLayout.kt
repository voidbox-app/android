package org.cryptomator.presentation.ui.layout

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import org.cryptomator.presentation.R

/** Own view, as Material has no banner: the debug mode strip above a screen's content. */
class DebugModeStripLayout(context: Context, content: View) : LinearLayout(context) {

	private val strip: View = LayoutInflater.from(context).inflate(R.layout.view_debug_mode_strip, this, false)
	private val stripPaddingLeft = strip.paddingLeft
	private val stripPaddingRight = strip.paddingRight

	init {
		orientation = VERTICAL
		addView(strip)
		addView(content, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

		// takes the status bar inset itself so the toolbar below gets none
		ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
			if (strip.isVisible) {
				val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
				updatePadding(top = bars.top)
				strip.updatePadding(left = stripPaddingLeft + bars.left, right = stripPaddingRight + bars.right)
				insets.inset(0, bars.top, 0, 0)
			} else {
				updatePadding(top = 0)
				insets
			}
		}
	}

	fun showStrip(show: Boolean) {
		if (strip.isVisible == show) {
			return
		}
		strip.isVisible = show
		ViewCompat.requestApplyInsets(this)
	}
}
