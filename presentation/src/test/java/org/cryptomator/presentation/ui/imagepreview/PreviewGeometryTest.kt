package org.cryptomator.presentation.ui.imagepreview

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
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
		"image/jpeg, false, , true",
		"image/png, false, , true",
		"image/webp, false, , true",
		"image/webp, true, , false",
		"image/gif, false, , false",
		"image/gif, true, , false",
		"image/bmp, false, , false",
		"image/heif, false, 6, true",
		"image/heic, false, 1, true",
		"image/heif, false, , false",
		"image/heic, false, , false",
		"image/heic, true, 6, false",
		"image/avif, false, , false",
		"image/avif, false, 6, false",
		"image/x-adobe-dng, false, , false",
		"IMAGE/JPEG, false, , true"
	)
	fun `tiles need a supported format and for HEIF its container rotation`(mimeType: String, animated: Boolean, heifOrientation: Int?, expected: Boolean) {
		assertEquals(expected, PreviewGeometry.tilesSupported(mimeType, animated, heifOrientation))
	}

	@Test
	fun `tilesSupported is false without a type`() {
		assertFalse(PreviewGeometry.tilesSupported(null, animated = false, heifOrientation = 1))
	}

	@ParameterizedTest
	@CsvSource("0, 1", "90, 6", "180, 3", "270, 8", "' 90', 6")
	fun `the platform's rotation maps to the orientation its HEIF decoder turns by`(rotation: String, orientation: Int) {
		assertEquals(orientation, PreviewGeometry.orientationForRotation(rotation))
	}

	@ParameterizedTest
	@ValueSource(strings = ["", "45", "-90", "360", "1", "90.0", "abc"])
	fun `a malformed rotation gives no orientation`(rotation: String) {
		assertNull(PreviewGeometry.orientationForRotation(rotation))
	}

	@Test
	fun `an absent rotation gives no orientation`() {
		assertNull(PreviewGeometry.orientationForRotation(null))
	}

	/**
	 * `irot` is counter-clockwise in units of 90 degrees; the platform reports `360 - 90 * irot` clockwise, 0 when
	 * unset (AOSP `ItemTable`, `StagefrightMetadataRetriever`). The rotated iPhone photo has `irot` 3 and EXIF 6: a
	 * quarter turn clockwise.
	 */
	@ParameterizedTest
	@CsvSource("0, 1", "1, 8", "2, 3", "3, 6")
	fun `every irot angle comes out as the turn the platform HEIF decoder makes`(irot: Int, orientation: Int) {
		val reported = if (irot == 0) "0" else (360 - 90 * irot).toString()

		assertEquals(orientation, PreviewGeometry.orientationForRotation(reported))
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
}
