package org.cryptomator.presentation.ui.adapter

import android.content.Context
import android.text.Layout
import android.text.TextUtils
import android.util.AttributeSet
import com.google.android.material.textview.MaterialTextView
import org.cryptomator.presentation.util.FittingText

/**
 * One line of text cut in the middle when it does not fit, measured with this view's own paint (letter spacing
 * included) and cut again whenever the width changes. Used instead of ellipsize="middle", which renders the M3 text
 * appearances with a gap and clips them. The cell gives screen readers the whole text as content description.
 */
class MiddleCutTextView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : MaterialTextView(context, attrs) {

	private var whole: String = ""
	private var fittedTo = NOT_FITTED

	init {
		// one line that is clipped, never wrapped, if a measurement is ever off by a pixel
		setSingleLine(true)
		ellipsize = null
	}

	/** The text to show; what is drawn may be shorter. */
	var wholeText: String
		get() = whole
		set(value) {
			whole = value
			fittedTo = NOT_FITTED
			requestLayout()
		}

	override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
		val available = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
			UNLIMITED
		} else {
			MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
		}
		if (available != fittedTo) {
			fittedTo = available
			// without preserveLength the platform returns a plain shortened string, no zero-width fillers; its result is
			// measured again as a whole, as it can come out wider than asked
			val fitted = if (available == UNLIMITED) {
				whole
			} else {
				FittingText.cutToFit(
					available.toFloat(),
					{ width -> TextUtils.ellipsize(whole, paint, width, TextUtils.TruncateAt.MIDDLE).toString() },
					{ Layout.getDesiredWidth(it, paint) },
					whole
				).toString()
			}
			if (fitted != text.toString()) {
				text = fitted
			}
		}
		super.onMeasure(widthMeasureSpec, heightMeasureSpec)
	}

	private companion object {

		const val NOT_FITTED = -1
		const val UNLIMITED = Int.MAX_VALUE
	}
}
