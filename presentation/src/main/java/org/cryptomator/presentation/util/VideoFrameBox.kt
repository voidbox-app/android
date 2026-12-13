package org.cryptomator.presentation.util

/**
 * The square box a video frame is scaled into so that its short side comes out at the wanted size. The frame keeps
 * its proportions inside the box, so the box follows the long side; being square, it fits landscape and portrait
 * (rotated) clips alike.
 */
object VideoFrameBox {

	/**
	 * ceil(px · long / short) from the clip's [width] and [height], never more than the clip's own long side (small
	 * clips are not enlarged); px · 2 when the size is unknown.
	 */
	fun side(px: Int, width: Int?, height: Int?): Int {
		if (width == null || height == null || width <= 0 || height <= 0) {
			return px * 2
		}
		val long = maxOf(width, height).toLong()
		val short = minOf(width, height).toLong()
		val box = (px * long + short - 1) / short
		return minOf(box, long).toInt()
	}
}
