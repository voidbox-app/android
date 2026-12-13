package org.cryptomator.presentation.ui.adapter

import android.content.Context
import android.text.Layout
import android.text.TextUtils
import android.util.AttributeSet
import com.google.android.material.textview.MaterialTextView
import org.cryptomator.presentation.util.FittingText

/**
 * One line of text cut in the middle when it does not fit, measured with this view's own paint (letter spacing
 * included) and cut again whenever the width changes. Used instead of ellipsize="middle" (see [FittingText]).
 * The cell gives screen readers the whole text as content description.
 */
class MiddleCutTextView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : MaterialTextView(context, attrs) {

	/** The text to show; what is drawn may be shorter. */
	var wholeText: String = ""
		set(value) {
			field = value
			fittedTo = NOT_FITTED
			requestLayout()
		}
	private var fittedTo = NOT_FITTED

	init {
		// one line that is clipped, never wrapped, if a measurement is ever off by a pixel
		setSingleLine(true)
		ellipsize = null
	}

	override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
		val available = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
			UNLIMITED
		} else {
			MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
		}
		if (available != fittedTo) {
			fittedTo = available
			// without preserveLength the platform returns a plain shortened string, no zero-width fillers
			val fitted = if (available == UNLIMITED) {
				wholeText
			} else {
				FittingText.cutToFit(
					available.toFloat(),
					{ width -> TextUtils.ellipsize(wholeText, paint, width, TextUtils.TruncateAt.MIDDLE).toString() },
					{ Layout.getDesiredWidth(it, paint) },
					wholeText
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
