package org.cryptomator.presentation.ui.imagepreview

import com.github.panpf.zoomimage.util.IntSizeCompat
import com.github.panpf.zoomimage.zoom.ContentScaleCompat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PdfPageZoomTest {

	@Test
	fun `a portrait page on a portrait phone zooms to sixteen times fit, double tap to twice fit`() {
		// PdfPages renders at twice the screen width: 2160 px for a 1080 px wide phone
		val page = PixelSize(2160, 2795)
		val fit = fitScale(PixelSize(1080, 2200), page)

		val scales = PdfPageZoom.calculate(fit)

		assertEquals(0.5f, scales.min, DELTA)
		assertEquals(1f, scales.doubleTap, DELTA)
		assertEquals(8f, scales.max, DELTA)
		assertEquals(16f, scales.max / scales.min, DELTA)
		assertEquals(2f, scales.doubleTap / scales.min, DELTA)
	}

	@Test
	fun `a portrait page on a landscape phone reaches eight screen pixels per page pixel`() {
		// 2 x 2400 is capped at 2400 px
		val page = PixelSize(2400, 3106)
		val fit = fitScale(PixelSize(2400, 950), page)

		val scales = PdfPageZoom.calculate(fit)

		assertEquals(fit, scales.min, DELTA)
		assertEquals(1f, scales.doubleTap, DELTA)
		assertEquals(8f, scales.max, DELTA)
	}

	@Test
	fun `when fit already shows the page one to one, double tap stays at fit`() {
		val scales = PdfPageZoom.calculate(1.25f)

		assertEquals(1.25f, scales.min, DELTA)
		assertEquals(1.25f, scales.doubleTap, DELTA)
		assertEquals(8f, scales.max, DELTA)
	}

	@Test
	fun `the maximum never falls below fit`() {
		val scales = PdfPageZoom.calculate(9f)

		assertEquals(ZoomLimits.Scales(9f, 9f, 9f), scales)
	}

	@Test
	fun `an empty page does not zoom`() {
		assertEquals(ZoomLimits.Scales(0f, 0f, 0f), PdfPageZoom.calculate(0f))
	}

	@Test
	fun `the calculator hands the limits to ZoomImage`() {
		val result = PdfPageScalesCalculator.calculateWithBase(
			containerSize = IntSizeCompat(1080, 2200),
			contentSize = IntSizeCompat(2160, 2795),
			contentOriginSize = IntSizeCompat(0, 0),
			contentScale = ContentScaleCompat.Fit,
			baseScale = 0.5f,
			initialScale = 0.5f,
		)

		assertEquals(0.5f, result.minScale, DELTA)
		assertEquals(1f, result.mediumScale, DELTA)
		assertEquals(8f, result.maxScale, DELTA)
	}

	private fun fitScale(container: PixelSize, content: PixelSize): Float = minOf(container.width / content.width.toFloat(), container.height / content.height.toFloat())

	companion object {

		private const val DELTA = 0.001f
	}
}
