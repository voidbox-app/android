package org.cryptomator.presentation.viewer.image

import org.cryptomator.presentation.ui.imagepreview.PixelSize
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class HeavyImageRuleTest {

	/**
	 * A 1080 x 2400 phone (preview box 2400 x 2400) with 4, 8 or 16 GiB of memory; then the exact edges of both
	 * boundaries on a phone of 16 x 536 900 000 bytes (heavy above 536 900 000, too large above 1 073 800 000; box =
	 * size, so the need is 10 bytes per pixel for a progressive JPEG).
	 */
	@ParameterizedTest
	@CsvSource(
		"ROWS, 12000, 8400, 2400, 2400, 4294967296, DECODE",
		"COEFFICIENTS, 12000, 8400, 2400, 2400, 4294967296, TOO_LARGE",
		"COEFFICIENTS, 12000, 8400, 2400, 2400, 8589934592, HEAVY",
		"COEFFICIENTS, 12000, 8400, 2400, 2400, 17179869184, DECODE",
		"COEFFICIENTS, 8000, 6000, 2400, 2400, 4294967296, HEAVY",
		"COEFFICIENTS, 8000, 6000, 2400, 2400, 8589934592, DECODE",
		"FULL_FRAME, 3000, 3000, 2400, 2400, 4294967296, DECODE",
		"FULL_FRAME, 30000, 30000, 2400, 2400, 17179869184, TOO_LARGE",
		"FULL_FRAME, 16383, 16383, 2400, 2400, 8589934592, TOO_LARGE",
		"FULL_FRAME, 16383, 16383, 2400, 2400, 17179869184, HEAVY",
		"DEEP_FULL_FRAME, 11000, 11000, 2400, 2400, 4294967296, TOO_LARGE",
		"DEEP_FULL_FRAME, 11000, 11000, 2400, 2400, 8589934592, HEAVY",
		"DEEP_FULL_FRAME, 11000, 11000, 2400, 2400, 17179869184, DECODE",
		"FULL_FRAME, 2147483647, 2147483647, 2400, 2400, 17179869184, TOO_LARGE",
		"COEFFICIENTS, 7000, 7670, 7000, 7670, 8590400000, DECODE",
		"COEFFICIENTS, 7000, 7671, 7000, 7671, 8590400000, HEAVY",
		"COEFFICIENTS, 10000, 10738, 10000, 10738, 8590400000, HEAVY",
		"COEFFICIENTS, 10000, 10739, 10000, 10739, 8590400000, TOO_LARGE",
		"COEFFICIENTS, 0, 8400, 2400, 2400, 4294967296, DECODE"
	)
	fun `heavy above a sixteenth of the device's total memory, too large for it above an eighth`(
		layout: String,
		width: Int,
		height: Int,
		boxWidth: Int,
		boxHeight: Int,
		totalMemory: Long,
		expected: String,
	) {
		val outcome = HeavyImageRule.decide(DecodeLayout.valueOf(layout), PixelSize(width, height), PixelSize(boxWidth, boxHeight), DeviceMemory(totalMemory))
		assertEquals(HeavyOutcome.valueOf(expected), outcome)
	}

	@Test
	fun `a heavy image offers the compressed version first and the original second`() {
		assertEquals(HeavyAction.SHOW_COMPRESSED to HeavyAction.SHOW_ORIGINAL, HeavyImageRule.placeholderActions(tooLarge = false))
	}

	@Test
	fun `an image too large for the device offers the compressed version first and another app second`() {
		assertEquals(HeavyAction.SHOW_COMPRESSED to HeavyAction.OPEN_IN_ANOTHER_APP, HeavyImageRule.placeholderActions(tooLarge = true))
	}

	@ParameterizedTest
	@CsvSource(
		"image/jpeg, COEFFICIENTS, COEFFICIENTS",
		"image/jpeg, ROWS, ROWS",
		"image/jpeg, , ROWS",
		"image/png, FULL_FRAME, FULL_FRAME",
		"image/png, DEEP_FULL_FRAME, DEEP_FULL_FRAME",
		"image/png, , ROWS",
		"image/webp, FULL_FRAME, FULL_FRAME",
		"image/webp, , ROWS",
		"image/gif, , FULL_FRAME",
		"image/heic, , FULL_FRAME",
		", , ROWS"
	)
	fun `each format has its layout, and a header that is not known counts as rows`(mimeType: String?, scanned: String?, expected: String) {
		assertEquals(DecodeLayout.valueOf(expected), HeavyImageRule.layoutOf(mimeType) { scanned?.let(DecodeLayout::valueOf) })
	}

	@Test
	fun `a header is read only for the format at hand`() {
		val scanned = mutableListOf<ScannedFormat>()
		HeavyImageRule.layoutOf("image/gif") { scanned.add(it); null }
		HeavyImageRule.layoutOf("image/png") { scanned.add(it); null }
		assertEquals(listOf(ScannedFormat.PNG), scanned)
	}
}
