package org.cryptomator.presentation.ui.layout

import android.content.Context
import android.util.AttributeSet
import android.view.View
import com.google.android.material.textfield.TextInputEditText

class PasswordEditText(context: Context, attrs: AttributeSet?) : TextInputEditText(context, attrs) {

	override fun findViewsWithText(outViews: ArrayList<View>, searched: CharSequence?, flags: Int) {
		val showsTextAsTyped = transformationMethod == null
		super.findViewsWithText(outViews, searched, if (showsTextAsTyped) flags else flags and FIND_VIEWS_WITH_TEXT.inv())
	}
}
