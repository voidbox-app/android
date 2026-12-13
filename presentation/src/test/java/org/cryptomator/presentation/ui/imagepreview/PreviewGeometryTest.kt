package org.cryptomator.presentation.ui.imagepreview

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class PreviewGeometryTest {

	@ParameterizedTest
	@CsvSource(
		"4000, 3000, 1080, 2400, 1080, 810",
		"3000, 4000, 1080, 2400, 1080, 1440",
		"12000, 8400, 2400, 1080, 1543, 1080",
		"1080, 30000, 1080, 2400, 86, 2400",
		"64, 64, 1080, 2400, 64, 64",
		"1080, 2400, 1080, 2400, 1080, 2400",
		"100000, 1, 1080, 2400, 1080, 1"
	)
	fun `fitInside keeps the aspect ratio and never enlarges`(width: Int, height: Int, boxWidth: Int, boxHeight: Int, expectedWidth: Int, expectedHeight: Int) {
		assertEquals(PixelSize(expectedWidth, expectedHeight), PreviewGeometry.fitInside(PixelSize(width, height), PixelSize(boxWidth, boxHeight)))
	}

	@Test
	fun `previewBox is the screen for formats with tiles and a square of the long side for the others`() {
		val screen = PixelSize(1080, 2400)

		assertEquals(screen, PreviewGeometry.previewBox(screen, tilesSupported = true))
		assertEquals(PixelSize(2400, 2400), PreviewGeometry.previewBox(screen, tilesSupported = false))
	}

	@ParameterizedTest
	@CsvSource(
		"12000, 8400, 2856, 1999, 4",
		"12000, 8400, 3000, 2100, 4",
		"12000, 8400, 3001, 2100, 2",
		"4000, 3000, 1080, 810, 2",
		"1000, 1000, 1000, 1000, 1",
		"1000, 1000, 999, 999, 1",
		"1000, 1000, 500, 500, 2",
		"1000, 1000, 0, 0, 512"
	)
	fun `sampleSize is the largest power of two that still covers the target`(rawWidth: Int, rawHeight: Int, targetWidth: Int, targetHeight: Int, expected: Int) {
		val sample = PreviewGeometry.sampleSize(PixelSize(rawWidth, rawHeight), PixelSize(targetWidth, targetHeight))

		assertEquals(expected, sample)
		assertTrue(rawWidth / sample >= maxOf(1, targetWidth) && rawHeight / sample >= maxOf(1, targetHeight))
	}

	@ParameterizedTest
	@CsvSource(
		"image/jpeg, false, 26, true",
		"image/png, false, 28, true",
		"image/webp, false, 28, true",
		"image/webp, true, 28, false",
		"image/gif, false, 28, false",
		"image/gif, true, 28, false",
		"image/bmp, false, 34, false",
		"image/heif, false, 28, true",
		"image/heic, false, 26, false",
		"image/avif, false, 36, false",
		"image/avif, false, 37, false",
		"image/x-adobe-dng, false, 34, false",
		"image/x-ico, false, 34, false",
		"IMAGE/JPEG, false, 34, true"
	)
	fun `tilesSupported follows the platform region decoder`(mimeType: String, animated: Boolean, sdkInt: Int, expected: Boolean) {
		assertEquals(expected, PreviewGeometry.tilesSupported(mimeType, animated, sdkInt))
	}

	@Test
	fun `tilesSupported is false without a type`() {
		assertFalse(PreviewGeometry.tilesSupported(null, animated = false, sdkInt = 37))
	}

	@ParameterizedTest
	@ValueSource(ints = [5, 6, 7, 8])
	fun `orientations 5 to 8 swap width and height`(orientation: Int) {
		assertEquals(PixelSize(3000, 4000), PreviewGeometry.orientedSize(PixelSize(4000, 3000), orientation))
	}

	@ParameterizedTest
	@ValueSource(ints = [0, 1, 2, 3, 4, 9, -1])
	fun `other orientations keep width and height`(orientation: Int) {
		assertEquals(PixelSize(4000, 3000), PreviewGeometry.orientedSize(PixelSize(4000, 3000), orientation))
	}

	/**
	 * A stored image 4 x 2 pixels. Where do the centres of its top left and top right pixels land on screen?
	 * Expected values follow the EXIF definition of the orientation tag ("the 0th row is the visual ...").
	 */
	@ParameterizedTest
	@CsvSource(
		"1, 4, 2, 0.5, 0.5, 3.5, 0.5", // as stored
		"2, 4, 2, 3.5, 0.5, 0.5, 0.5", // mirrored left to right
		"3, 4, 2, 3.5, 1.5, 0.5, 1.5", // turned 180 degrees
		"4, 4, 2, 0.5, 1.5, 3.5, 1.5", // mirrored top to bottom
		"5, 2, 4, 0.5, 0.5, 0.5, 3.5", // top row becomes the left column, read downwards
		"6, 2, 4, 1.5, 0.5, 1.5, 3.5", // top row becomes the right column, read downwards (turned 90 clockwise)
		"7, 2, 4, 1.5, 3.5, 1.5, 0.5", // top row becomes the right column, read upwards
		"8, 2, 4, 0.5, 3.5, 0.5, 0.5", // top row becomes the left column, read upwards (turned 90 counter-clockwise)
		"0, 4, 2, 0.5, 0.5, 3.5, 0.5" // undefined: as stored
	)
	fun `previewMatrix turns and mirrors like the EXIF orientation says`(orientation: Int, outWidth: Int, outHeight: Int, topLeftX: Float, topLeftY: Float, topRightX: Float, topRightY: Float) {
		val values = PreviewGeometry.previewMatrix(PixelSize(4, 2), orientation, 1f, 1f)

		assertPoint(topLeftX, topLeftY, map(values, 0.5f, 0.5f))
		assertPoint(topRightX, topRightY, map(values, 3.5f, 0.5f))
		assertBounds(values, PixelSize(4, 2), PixelSize(outWidth, outHeight))
		assertEquals(PixelSize(outWidth, outHeight), PreviewGeometry.orientedSize(PixelSize(4, 2), orientation))
	}

	@ParameterizedTest
	@ValueSource(ints = [1, 2, 3, 4, 5, 6, 7, 8])
	fun `previewMatrix scales before it turns`(orientation: Int) {
		val raw = PixelSize(4000, 3000)
		val rawTarget = PixelSize(1000, 750)

		val values = PreviewGeometry.previewMatrix(raw, orientation, rawTarget.width / raw.width.toFloat(), rawTarget.height / raw.height.toFloat())

		assertBounds(values, raw, PreviewGeometry.orientedSize(rawTarget, orientation))
	}

	@Test
	fun `changesPixels is false only for the stored orientation`() {
		assertFalse(PreviewGeometry.changesPixels(0))
		assertFalse(PreviewGeometry.changesPixels(1))
		(2..8).forEach { assertTrue(PreviewGeometry.changesPixels(it)) }
	}

	@ParameterizedTest
	@ValueSource(ints = [2, 3, 4, 5, 6, 7, 8])
	fun `a PNG with an EXIF orientation leaves the first path`(orientation: Int) {
		assertTrue(PreviewGeometry.leaveToSecondPath("image/png") { orientation })
		assertTrue(PreviewGeometry.leaveToSecondPath("IMAGE/PNG") { orientation })
	}

	@ParameterizedTest
	@ValueSource(ints = [0, 1, 9, -1])
	fun `a PNG drawn as stored stays on the first path`(orientation: Int) {
		assertFalse(PreviewGeometry.leaveToSecondPath("image/png") { orientation })
	}

	@ParameterizedTest
	@ValueSource(strings = ["image/jpeg", "image/webp", "image/heic", "image/heif", "image/avif", "image/gif", "image/bmp", "image/x-ico"])
	fun `other formats stay on the first path and their orientation is not read`(mimeType: String) {
		assertFalse(PreviewGeometry.leaveToSecondPath(mimeType) { throw AssertionError("orientation read for $mimeType") })
	}

	@Test
	fun `a file without a type stays on the first path`() {
		assertFalse(PreviewGeometry.leaveToSecondPath(null) { throw AssertionError("orientation read") })
	}

	@Test
	fun `isSmallerThan needs both sides smaller`() {
		assertTrue(PixelSize(1080, 810).isSmallerThan(PixelSize(4000, 3000)))
		assertFalse(PixelSize(1080, 500).isSmallerThan(PixelSize(1081, 500)))
		assertFalse(PixelSize(64, 64).isSmallerThan(PixelSize(64, 64)))
	}

	private fun map(values: FloatArray, x: Float, y: Float): Pair<Float, Float> = (values[0] * x + values[1] * y + values[2]) to (values[3] * x + values[4] * y + values[5])

	private fun assertPoint(expectedX: Float, expectedY: Float, actual: Pair<Float, Float>) {
		assertEquals(expectedX, actual.first, DELTA)
		assertEquals(expectedY, actual.second, DELTA)
	}

	/** The stored image lands exactly on 0, 0 to [out]. */
	private fun assertBounds(values: FloatArray, raw: PixelSize, out: PixelSize) {
		val corners = listOf(0f to 0f, raw.width.toFloat() to 0f, 0f to raw.height.toFloat(), raw.width.toFloat() to raw.height.toFloat()).map { (x, y) -> map(values, x, y) }
		assertEquals(0f, corners.minOf { it.first }, DELTA)
		assertEquals(0f, corners.minOf { it.second }, DELTA)
		assertEquals(out.width.toFloat(), corners.maxOf { it.first }, DELTA)
		assertEquals(out.height.toFloat(), corners.maxOf { it.second }, DELTA)
	}

	companion object {

		private const val DELTA = 0.001f
	}
}
