package org.cryptomator.presentation.ui.imagepreview

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class OutputModeRuleTest {

	/**
	 * Tiles "-": the page has no tiles. NONE: tiles not turned. PLATFORM: turned by the platform's matrix-based bitmap
	 * creation (the app's HEIF tiles). ZOOMIMAGE: turned by ZoomImage's helper (turned JPEG, PNG, WebP).
	 */
	@ParameterizedTest
	@CsvSource(
		// the API levels: gain maps from 34, a colour mode change while the window is shown from 29
		"34, true, false, -, true, false, HDR",
		"33, true, false, -, false, false, ORDINARY",
		"29, false, true, -, false, true, WIDE_COLOR",
		"28, false, true, -, false, false, ORDINARY",
		// tiles that keep the gain map and the colour space; HDR before wide colour
		"34, true, true, NONE, true, true, HDR",
		"34, true, false, PLATFORM, true, false, HDR",
		"34, false, true, PLATFORM, false, true, WIDE_COLOR",
		// ZoomImage's turn loses the gain map and the colour space
		"34, true, false, ZOOMIMAGE, false, false, ORDINARY",
		"34, false, true, ZOOMIMAGE, false, false, ORDINARY",
		"34, true, true, ZOOMIMAGE, false, false, ORDINARY"
	)
	fun `a mode only when the preview and every tile carry what it shows`(
		apiLevel: Int,
		previewGainmap: Boolean,
		previewWideGamut: Boolean,
		tiles: String,
		expectedHdr: Boolean,
		expectedWideColor: Boolean,
		expectedMode: String,
	) {
		val output = OutputModeRule.decide(apiLevel, previewGainmap, previewWideGamut, if (tiles == "-") null else TileTurn.valueOf(tiles))

		assertEquals(PageOutput(expectedHdr, expectedWideColor), output)
		assertEquals(OutputMode.valueOf(expectedMode), output.mode)
	}

	@ParameterizedTest
	@CsvSource(
		"true, false, true, HDR",
		"true, false, false, ORDINARY",
		"false, true, true, WIDE_COLOR",
		"true, true, true, HDR",
		"true, true, false, WIDE_COLOR"
	)
	fun `the window is HDR only where the display has HDR headroom, else wide colour only for wide colour content`(
		hdr: Boolean,
		wideColor: Boolean,
		hdrAvailable: Boolean,
		expected: String,
	) {
		assertEquals(OutputMode.valueOf(expected), PageOutput(hdr, wideColor).windowMode(hdrAvailable))
	}

	@ParameterizedTest
	@CsvSource(
		"1, NONE",
		"6, PLATFORM"
	)
	fun `HEIF tiles are turned by the app's decoder by the container rotation, the EXIF orientation is not read`(heifOrientation: Int, expected: String) {
		assertEquals(TileTurn.valueOf(expected), OutputModeRule.tileTurn(heifOrientation) { throw AssertionError("must not be read") })
	}

	@ParameterizedTest
	@CsvSource(
		"1, NONE",
		"2, ZOOMIMAGE",
		"8, ZOOMIMAGE",
		"9, NONE"
	)
	fun `other tiles are turned by ZoomImage by the EXIF orientation`(exifOrientation: Int, expected: String) {
		assertEquals(TileTurn.valueOf(expected), OutputModeRule.tileTurn(null) { exifOrientation })
	}
}
