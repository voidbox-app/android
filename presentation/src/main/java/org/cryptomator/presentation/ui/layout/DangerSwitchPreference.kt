package org.cryptomator.presentation.ui.layout

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.util.AttributeSet
import android.widget.TextView
import androidx.preference.PreferenceViewHolder
import androidx.preference.SwitchPreferenceCompat
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import org.cryptomator.presentation.R

class DangerSwitchPreference(context: Context, attrs: AttributeSet?) : SwitchPreferenceCompat(context, attrs), RowBackground {

	private val rule: ConfirmBeforeDanger

	var onDangerRequested: (() -> Unit)? = null

	init {
		val attributes = context.obtainStyledAttributes(attrs, R.styleable.DangerSwitchPreference)
		check(attributes.hasValue(R.styleable.DangerSwitchPreference_dangerWhenChecked)) { "dangerWhenChecked missing for $key" }
		rule = ConfirmBeforeDanger(attributes.getBoolean(R.styleable.DangerSwitchPreference_dangerWhenChecked, false))
		attributes.recycle()
	}

	private val isDangerous: Boolean
		get() = rule.isDangerous(isChecked)

	override val rowBackgroundAttr: Int?
		get() = if (isDangerous) com.google.android.material.R.attr.colorErrorContainer else null

	override fun onClick() {
		rule.request(!isChecked, { onDangerRequested?.invoke() }, ::store)
	}

	fun confirmDanger() {
		rule.confirm(::store)
	}

	private fun store(value: Boolean) {
		if (callChangeListener(value)) {
			isChecked = value
		}
	}

	override fun onBindViewHolder(holder: PreferenceViewHolder) {
		super.onBindViewHolder(holder)
		val view = holder.itemView
		val dangerous = isDangerous
		val onErrorContainer = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnErrorContainer)
		val titleColor = if (dangerous) onErrorContainer else MaterialColors.getColor(view, androidx.appcompat.R.attr.colorError)
		val summaryColor = if (dangerous) onErrorContainer else MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurfaceVariant)
		(holder.findViewById(android.R.id.title) as? TextView)?.setTextColor(titleColor)
		(holder.findViewById(android.R.id.summary) as? TextView)?.setTextColor(summaryColor)
		(holder.findViewById(androidx.preference.R.id.switchWidget) as? MaterialSwitch)?.let { tint(it, dangerous) }
	}

	private fun tint(switch: MaterialSwitch, dangerous: Boolean) {
		val defaults = switch.getTag(R.id.danger_switch_default_tints) as? SwitchTints
			?: SwitchTints(switch.trackTintList, switch.thumbTintList, switch.trackDecorationTintList).also { switch.setTag(R.id.danger_switch_default_tints, it) }
		if (!dangerous) {
			switch.trackTintList = defaults.track
			switch.thumbTintList = defaults.thumb
			switch.trackDecorationTintList = defaults.trackDecoration
			return
		}
		val error = MaterialColors.getColor(switch, androidx.appcompat.R.attr.colorError)
		if (isChecked) {
			switch.trackTintList = ColorStateList.valueOf(error)
			switch.thumbTintList = ColorStateList.valueOf(MaterialColors.getColor(switch, com.google.android.material.R.attr.colorOnError))
			switch.trackDecorationTintList = defaults.trackDecoration
		} else {
			switch.trackTintList = ColorStateList.valueOf(Color.TRANSPARENT)
			switch.thumbTintList = ColorStateList.valueOf(error)
			switch.trackDecorationTintList = ColorStateList.valueOf(error)
		}
	}

	private class SwitchTints(val track: ColorStateList?, val thumb: ColorStateList?, val trackDecoration: ColorStateList?)
}
