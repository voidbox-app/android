package org.cryptomator.presentation.ui.layout

import android.content.Context
import android.util.AttributeSet
import android.widget.TextView
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceViewHolder
import com.google.android.material.color.MaterialColors

class DangerPreferenceCategory(context: Context, attrs: AttributeSet?) : PreferenceCategory(context, attrs) {

	override fun onBindViewHolder(holder: PreferenceViewHolder) {
		super.onBindViewHolder(holder)
		val title = holder.findViewById(android.R.id.title) as? TextView ?: return
		title.setTextColor(MaterialColors.getColor(title, androidx.appcompat.R.attr.colorError))
	}
}
