package org.cryptomator.presentation.ui.adapter

/** Which item to keep in the first visible row when items are inserted or removed. */
object FirstVisibleItem {

	const val NONE = -1

	/**
	 * The position in [after] of the item that was first visible at [firstVisible] in [before], or of the next one that
	 * is still there if it was removed; at the top of the folder ([atTop]) the first position, so the view stays at the
	 * top and a new first item shows. [NONE] when nothing was inserted or removed or there is nothing to keep.
	 */
	fun <T> positionToKeep(before: List<T>, after: List<T>, firstVisible: Int, atTop: Boolean): Int {
		if (before.size == after.size || after.isEmpty()) {
			return NONE
		}
		if (atTop) {
			return 0
		}
		if (firstVisible !in before.indices) {
			return NONE
		}
		for (index in firstVisible until before.size) {
			val position = after.indexOf(before[index])
			if (position >= 0) {
				return position
			}
		}
		return after.lastIndex
	}
}
