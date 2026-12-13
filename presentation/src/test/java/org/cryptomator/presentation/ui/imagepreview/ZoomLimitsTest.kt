package org.cryptomator.presentation.ui.imagepreview

import com.github.panpf.zoomimage.util.IntSizeCompat
import com.github.panpf.zoomimage.zoom.ContentScaleCompat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ZoomLimitsTest {

	private val portraitScreen = PixelSize(1080, 2400)

	@Test
	fun `a small image can be enlarged to five times fit`() {
		val content = PixelSize(64, 64)
		val fit = fitScale(portraitScreen, content)

		val scales = ZoomLimits.calculate(portraitScreen, content, original = content, fitScale = fit)

		assertEquals(fit, scales.min, DELTA)
		assertEquals(5f * fit, scales.max, DELTA)
		assertEquals(3f * fit, scales.doubleTap, DELTA)
	}

	@Test
	fun `a 100 megapixel photo goes to 8 screen pixels per image pixel, double tap shows one to one`() {
		val original = PixelSize(12000, 8400)
		val content = PreviewGeometry.fitInside(original, portraitScreen)
		val fit = fitScale(portraitScreen, content)
		val oneToOne = original.width / content.width.toFloat()

		val scales = ZoomLimits.calculate(portraitScreen, content, original, fit)

		assertEquals(fit, scales.min, DELTA)
		assertEquals(8f * oneToOne, scales.max, DELTA)
		assertEquals(oneToOne, scales.doubleTap, DELTA)
		assertTrue(scales.max / scales.min > 88f)
	}

	@Test
	fun `a 12 megapixel photo zooms to 8 screen pixels per image pixel, double tap shows one to one`() {
		val original = PixelSize(4000, 3000)
		val content = PreviewGeometry.fitInside(original, portraitScreen)
		val fit = fitScale(portraitScreen, content)

		val scales = ZoomLimits.calculate(portraitScreen, content, original, fit)

		assertEquals(8f * 4000f / 1080f, scales.max, DELTA)
		assertEquals(4000f / 1080f, scales.doubleTap, DELTA)
	}

	@Test
	fun `a portrait 12 megapixel photo double taps to three times fit`() {
		val original = PixelSize(3000, 4000)
		val content = PreviewGeometry.fitInside(original, portraitScreen)
		val fit = fitScale(portraitScreen, content)

		val scales = ZoomLimits.calculate(portraitScreen, content, original, fit)

		assertEquals(8f * 4000f / 1440f, scales.max, DELTA)
		assertEquals(3f * fit, scales.doubleTap, DELTA)
	}

	@Test
	fun `a screen-sized image zooms to 8 times, double tap to 3 times`() {
		val content = PixelSize(1080, 2400)

		val scales = ZoomLimits.calculate(portraitScreen, content, original = content, fitScale = 1f)

		assertEquals(1f, scales.min, DELTA)
		assertEquals(3f, scales.doubleTap, DELTA)
		assertEquals(8f, scales.max, DELTA)
	}

	@Test
	fun `the old viewer's depth on a dense phone is within reach`() {
		// the old viewer stopped at screen density / 160 dpi screen pixels per image pixel, about 3 on a 489 dpi phone
		val screen = PixelSize(1280, 2856)
		val original = PixelSize(4032, 3024)
		val content = PreviewGeometry.fitInside(original, screen)
		val fit = fitScale(screen, content)
		val oneToOne = original.width / content.width.toFloat()

		val scales = ZoomLimits.calculate(screen, content, original, fit)

		assertTrue(scales.max / oneToOne >= 489f / 160f)
	}

	@Test
	fun `max is at least five times fit and 8 screen pixels per image pixel, for any size`() {
		val containers = listOf(PixelSize(1080, 2400), PixelSize(2400, 1080), PixelSize(720, 1280), PixelSize(1440, 3120), PixelSize(1600, 2560))
		val sides = listOf(1, 2, 37, 64, 500, 1079, 1080, 1081, 2400, 4000, 8400, 12000, 30000, 65535)
		for (container in containers) {
			for (width in sides) {
				for (height in sides) {
					val original = PixelSize(width, height)
					for (box in listOf(container, PreviewGeometry.previewBox(container, tilesSupported = false))) {
						val content = PreviewGeometry.fitInside(original, box)
						val fit = fitScale(container, content)
						val oneToOne = maxOf(original.width / content.width.toFloat(), original.height / content.height.toFloat())

						val scales = ZoomLimits.calculate(container, content, original, fit)

						val case = "container $container original $original content $content"
						assertEquals(fit, scales.min, DELTA, case)
						assertTrue(scales.max >= 5f * fit * (1 - EPSILON), case)
						assertTrue(scales.max >= 8f * oneToOne * (1 - EPSILON), case)
						assertTrue(scales.doubleTap > scales.min, case)
						assertTrue(scales.doubleTap <= scales.max, case)
					}
				}
			}
		}
	}

	@Test
	fun `an unknown original size counts as the preview size`() {
		val content = PixelSize(1080, 810)

		val scales = ZoomLimits.calculate(portraitScreen, content, original = PixelSize(0, 0), fitScale = 1f)

		assertEquals(8f, scales.max, DELTA)
	}

	@Test
	fun `an empty preview does not zoom`() {
		val scales = ZoomLimits.calculate(portraitScreen, PixelSize(0, 0), PixelSize(4000, 3000), fitScale = 1f)

		assertEquals(ZoomLimits.Scales(1f, 1f, 1f), scales)
	}

	@Test
	fun `the calculator hands the limits to ZoomImage`() {
		val calculator = ViewerScalesCalculator(12000, 8400)

		val result = calculator.calculateWithBase(
			containerSize = IntSizeCompat(1080, 2400),
			contentSize = IntSizeCompat(1080, 756),
			contentOriginSize = IntSizeCompat(0, 0),
			contentScale = ContentScaleCompat.Fit,
			baseScale = 1f,
			initialScale = 1f,
		)

		assertEquals(1f, result.minScale, DELTA)
		assertEquals(12000f / 1080f, result.mediumScale, DELTA)
		assertEquals(8f * 12000f / 1080f, result.maxScale, DELTA)
	}

	private fun fitScale(container: PixelSize, content: PixelSize): Float = minOf(container.width / content.width.toFloat(), container.height / content.height.toFloat())

	companion object {

		private const val DELTA = 0.001f
		private const val EPSILON = 0.0001f
	}
}
