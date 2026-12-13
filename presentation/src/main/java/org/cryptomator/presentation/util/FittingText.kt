package org.cryptomator.presentation.util

/**
 * Cuts a path at its start in code, folder by folder, instead of TextView's start ellipsis: with letter spacing (LabelMedium)
 * TextView draws a gap for every character that ellipsis removes and clips the rest.
 * [cutAtStart]'s fits says whether a candidate fits the view; it must be true for shorter candidates whenever it is for longer ones.
 */
object FittingText {

	const val ELLIPSIS = "…"

	/** How many times [cutToFit] cuts at most. */
	const val MAX_CUTS = 4

	/**
	 * Path parts joined by [separator]; when too wide, parts give way from the start: "… › Quarterly reports 2025 › Final signed versions".
	 * If even "… › last" does not fit it is returned anyway, for the view to cut at the end.
	 */
	fun cutAtStart(parts: List<String>, separator: String, fits: (String) -> Boolean): String {
		val full = parts.joinToString(separator)
		if (parts.size < 2 || fits(full)) {
			return full
		}
		for (dropped in 1 until parts.size - 1) {
			val candidate = (listOf(ELLIPSIS) + parts.drop(dropped)).joinToString(separator)
			if (fits(candidate)) {
				return candidate
			}
		}
		return ELLIPSIS + separator + parts.last()
	}

	/**
	 * [cut] shortens a text for a width, [measure] gives the width of a result. A cut can measure wider than asked
	 * (an Arabic letter next to "…" takes another form), so a result wider than [width] is cut again for less, at most [MAX_CUTS] times.
	 * An empty result is returned as it is; if nothing fits within the cuts, the last result is returned for the view to cut at the end.
	 * With [whole], the uncut text, it is returned without a cut when it measures within [width].
	 */
	fun cutToFit(width: Float, cut: (Float) -> CharSequence, measure: (CharSequence) -> Float, whole: CharSequence? = null): CharSequence {
		if (whole != null && measure(whole) <= width) {
			return whole
		}
		var target = width
		var result = cut(target)
		repeat(MAX_CUTS - 1) {
			val excess = measure(result) - width
			if (excess <= 0f || result.isEmpty()) {
				return result
			}
			target -= maxOf(excess, 1f)
			if (target <= 0f) {
				return result
			}
			result = cut(target)
		}
		return result
	}
}
