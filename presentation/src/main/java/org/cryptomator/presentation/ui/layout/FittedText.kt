package org.cryptomator.presentation.ui.layout

import android.text.TextPaint
import android.view.View
import android.widget.TextView

/**
 * Keeps a one-line text shortened in code to the width of [view]: [set] takes a function from the view's paint and the width
 * for the text to the text, applies it now and again whenever the view's width changes (rotation, window size). Measuring with
 * the view's paint counts its letter spacing. Before the first layout the width is unbounded, so the text is set in full.
 * The view's width must not depend on its text (match_parent or a fixed width), otherwise the re-fit does not settle.
 */
class FittedText(private val view: TextView) : View.OnLayoutChangeListener {

	private var build: ((paint: TextPaint, width: Float) -> CharSequence)? = null

	init {
		view.addOnLayoutChangeListener(this)
	}

	fun set(build: (paint: TextPaint, width: Float) -> CharSequence) {
		this.build = build
		apply()
	}

	override fun onLayoutChange(v: View, left: Int, top: Int, right: Int, bottom: Int, oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int) {
		if (right - left != oldRight - oldLeft) {
			// a new text requests a layout, so it is set after this layout pass
			view.post { apply() }
		}
	}

	private fun apply() {
		val build = build ?: return
		val width = view.width - view.compoundPaddingLeft - view.compoundPaddingRight
		view.text = build(view.paint, if (width <= 0) Float.MAX_VALUE else width.toFloat())
	}
}
