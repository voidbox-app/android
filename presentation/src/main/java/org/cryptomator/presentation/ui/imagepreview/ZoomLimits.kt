package org.cryptomator.presentation.ui.imagepreview

import com.github.panpf.zoomimage.util.IntSizeCompat
import com.github.panpf.zoomimage.zoom.ContentScaleCompat
import com.github.panpf.zoomimage.zoom.ScalesCalculator

/**
 * Zoom steps of the image viewer. A scale is screen pixels per preview pixel, as ZoomImage counts it; "fit" is the
 * scale at which the whole image fits the screen, "one to one" the scale at which one pixel of the original image
 * takes one screen pixel.
 */
internal object ZoomLimits {

	const val MAX_TIMES_FIT = 5f
	const val MAX_TIMES_ONE_TO_ONE = 8f
	const val DOUBLE_TAP_TIMES_FIT = 3f

	data class Scales(val min: Float, val doubleTap: Float, val max: Float)

	/**
	 * Minimum: fit. Maximum: the larger of [MAX_TIMES_FIT] times fit and [MAX_TIMES_ONE_TO_ONE] times one to one,
	 * that is 8 screen pixels per pixel of the original, so that small images can be enlarged and every image can
	 * be looked at well past its own pixels. Double tap: one to one, filling the screen or [DOUBLE_TAP_TIMES_FIT]
	 * times fit, whichever is largest, never beyond the maximum; from there a pinch goes on to the maximum.
	 */
	fun calculate(container: PixelSize, content: PixelSize, original: PixelSize, fitScale: Float): Scales {
		if (content.width <= 0 || content.height <= 0 || fitScale <= 0f) {
			return Scales(fitScale, fitScale, fitScale)
		}
		val oneToOne = if (original.width > 0 && original.height > 0) {
			maxOf(original.width / content.width.toFloat(), original.height / content.height.toFloat())
		} else {
			1f
		}
		val fill = maxOf(container.width / content.width.toFloat(), container.height / content.height.toFloat())
		val max = maxOf(MAX_TIMES_FIT * fitScale, MAX_TIMES_ONE_TO_ONE * oneToOne)
		val doubleTap = minOf(max, maxOf(DOUBLE_TAP_TIMES_FIT * fitScale, fill, oneToOne))
		return Scales(fitScale, doubleTap, max)
	}
}

/**
 * Hands [ZoomLimits] to ZoomImage. The original size comes from the app's own decode, so the limits hold before the
 * tiles are ready and for formats without tiles.
 */
internal data class ViewerScalesCalculator(val originalWidth: Int, val originalHeight: Int) : ScalesCalculator {

	override fun calculateWithBase(
		containerSize: IntSizeCompat,
		contentSize: IntSizeCompat,
		contentOriginSize: IntSizeCompat,
		contentScale: ContentScaleCompat,
		baseScale: Float,
		initialScale: Float,
	): ScalesCalculator.Result {
		val scales = ZoomLimits.calculate(
			container = PixelSize(containerSize.width, containerSize.height),
			content = PixelSize(contentSize.width, contentSize.height),
			original = PixelSize(originalWidth, originalHeight),
			fitScale = baseScale,
		)
		return ScalesCalculator.Result(minScale = scales.min, mediumScale = scales.doubleTap, maxScale = scales.max)
	}

	@Deprecated("use calculateWithBase instead")
	override fun calculate(
		containerSize: IntSizeCompat,
		contentSize: IntSizeCompat,
		contentOriginSize: IntSizeCompat,
		contentScale: ContentScaleCompat,
		minScale: Float,
		initialScale: Float,
	): ScalesCalculator.Result = calculateWithBase(containerSize, contentSize, contentOriginSize, contentScale, minScale, initialScale)
}
