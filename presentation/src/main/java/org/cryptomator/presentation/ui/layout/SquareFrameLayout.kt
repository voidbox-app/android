package org.cryptomator.presentation.ui.layout

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout

/** A frame as tall as it is wide, such as the tile of a grid cell. */
class SquareFrameLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {

	override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
		super.onMeasure(widthMeasureSpec, widthMeasureSpec)
	}
}
