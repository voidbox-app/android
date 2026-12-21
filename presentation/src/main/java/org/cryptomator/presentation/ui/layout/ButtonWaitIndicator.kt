package org.cryptomator.presentation.ui.layout

import android.graphics.Color
import android.util.TypedValue
import android.view.View
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.CircularProgressIndicatorSpec
import com.google.android.material.progressindicator.IndeterminateDrawable
import org.cryptomator.presentation.R

class ButtonWaitIndicator(private val button: MaterialButton) {

	private var label: CharSequence? = null
	private var contentDescription: CharSequence? = null
	private var minWidth = 0

	val isShowing: Boolean
		get() = label != null

	fun show(waiting: Boolean) {
		if (waiting == isShowing) {
			return
		}
		if (waiting) {
			label = button.text
			contentDescription = button.contentDescription
			minWidth = button.minWidth
			button.minWidth = maxOf(minWidth, currentWidth())
			button.icon = indicator()
			button.iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
			button.iconPadding = 0
			button.contentDescription = contentDescription ?: label
			button.text = null
			ViewCompat.setStateDescription(button, button.context.getString(R.string.unlock_wait_connecting))
		} else {
			button.text = label
			button.icon = null
			button.minWidth = minWidth
			button.contentDescription = contentDescription
			ViewCompat.setStateDescription(button, null)
			label = null
			contentDescription = null
		}
	}

	private fun currentWidth(): Int {
		if (button.width > 0) {
			return button.width
		}
		// a wait restored on a re-created screen is shown before the first layout, when the width is still 0
		button.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
		return button.measuredWidth
	}

	private fun indicator(): IndeterminateDrawable<CircularProgressIndicatorSpec> {
		val context = button.context
		val spec = CircularProgressIndicatorSpec(context, null, 0, com.google.android.material.R.style.Widget_Material3_CircularProgressIndicator_ExtraSmall)
		spec.indicatorColors = intArrayOf(button.currentTextColor)
		spec.trackColor = Color.TRANSPARENT
		spec.indicatorSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, INDICATOR_SIZE_DP, context.resources.displayMetrics).toInt()
		spec.indicatorInset = 0
		return IndeterminateDrawable.createCircularDrawable(context, spec)
	}

	private companion object {

		const val INDICATOR_SIZE_DP = 18f
	}
}
