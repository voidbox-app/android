package org.cryptomator.presentation.ui.imagepreview

import com.github.panpf.zoomimage.util.IntSizeCompat
import com.github.panpf.zoomimage.zoom.ContentScaleCompat
import com.github.panpf.zoomimage.zoom.ScalesCalculator

/**
 * Zoom steps of a PDF page. A page is one bitmap that `PdfPages` renders at about twice the screen width, shown so
 * that one bitmap pixel is one content pixel; a scale is therefore screen pixels per rendered page pixel. The
 * maximum follows the image viewer's rule: one page pixel takes at most [ZoomLimits.MAX_TIMES_ONE_TO_ONE] screen
 * pixels.
 */
internal object PdfPageZoom {

	const val DOUBLE_TAP_SCREEN_PIXELS_PER_PAGE_PIXEL = 1f

	/**
	 * Minimum: fit. Maximum: [ZoomLimits.MAX_TIMES_ONE_TO_ONE] screen pixels per page pixel, never below fit. Double
	 * tap: one page pixel per screen pixel, kept between the two; when fit already reaches it, a double tap leaves
	 * the page as it is.
	 */
	fun calculate(fitScale: Float): ZoomLimits.Scales {
		if (fitScale <= 0f) {
			return ZoomLimits.Scales(fitScale, fitScale, fitScale)
		}
		val max = maxOf(fitScale, ZoomLimits.MAX_TIMES_ONE_TO_ONE)
		val doubleTap = DOUBLE_TAP_SCREEN_PIXELS_PER_PAGE_PIXEL.coerceIn(fitScale, max)
		return ZoomLimits.Scales(fitScale, doubleTap, max)
	}
}

/** Hands [PdfPageZoom] to ZoomImage. ZoomImage's base scale is the fit scale of the page. */
internal object PdfPageScalesCalculator : ScalesCalculator {

	override fun calculateWithBase(
		containerSize: IntSizeCompat,
		contentSize: IntSizeCompat,
		contentOriginSize: IntSizeCompat,
		contentScale: ContentScaleCompat,
		baseScale: Float,
		initialScale: Float,
	): ScalesCalculator.Result {
		val scales = PdfPageZoom.calculate(baseScale)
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

	override fun toString(): String = "PdfPageScalesCalculator"
}
