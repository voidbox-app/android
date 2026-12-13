package org.cryptomator.presentation.ui.adapter

import kotlin.math.floor

/**
 * Where the cells of the file browser's grid go. All lengths are in the same unit (pixels on the device, dp in the
 * design): columns = floor((width − 2·margin + gap) / (minimum cell + gap)), so no cell is narrower than the minimum.
 */
object BrowseFilesGridGeometry {

	/** The side margin: the wide one from [wideFrom] on. */
	fun margin(width: Float, margin: Float, wideMargin: Float, wideFrom: Float): Float {
		return if (width >= wideFrom) wideMargin else margin
	}

	fun columns(width: Float, margin: Float, gap: Float, minCell: Float): Int {
		return floor((width - 2 * margin + gap) / (minCell + gap)).toInt().coerceAtLeast(1)
	}

	/**
	 * The same offsets for every cell, whatever its column: half the [gap] on each side, the odd pixel on the right. The
	 * rest of the [margin] is the list's padding, so the outer cells keep the margin to the edges and the column count
	 * splits what is left into equal cells. Nothing depends on a cell's position, so nothing goes stale when cells move.
	 */
	fun spacing(margin: Int, gap: Int): Spacing {
		val cellLeft = gap / 2
		val cellRight = gap - cellLeft
		return Spacing(cellLeft, cellRight, margin - cellLeft, margin - cellRight)
	}

	data class Spacing(val cellLeft: Int, val cellRight: Int, val paddingLeft: Int, val paddingRight: Int)
}
