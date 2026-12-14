package org.cryptomator.presentation.ui.imagepreview

/** How the window shows a page: as an ordinary picture, in a wide colour gamut, or with HDR highlights. */
internal enum class OutputMode {
	ORDINARY,
	WIDE_COLOR,
	HDR,
}

/** Who turns the tiles of a page, which decides what a tile keeps of what the platform region decoder gives it. */
internal enum class TileTurn {

	/** Not turned: a tile keeps the gain map and the colour space of the decoded region. */
	NONE,

	/**
	 * Turned by the platform's matrix-based `Bitmap.createBitmap` ([turnBitmap]): the colour space and the gain map are
	 * kept. Gain maps exist only from [OutputModeRule.HDR_API], which the HDR mode requires anyway.
	 */
	PLATFORM,

	/**
	 * Turned by ZoomImage's `ExifOrientationHelper`: a new sRGB bitmap drawn on a software canvas, so no gain map and
	 * no wide colour space.
	 */
	ZOOMIMAGE,
}

/**
 * What the content of a page allows. [hdr]: the preview carries a gain map and every tile will carry it too, in the
 * same colours. [wideColor]: the preview is in a wide colour space and every tile will be in it too.
 */
internal data class PageOutput(val hdr: Boolean, val wideColor: Boolean) {

	/** The mode the rule chose for the content, whatever the screen can do. */
	val mode: OutputMode
		get() = when {
			hdr -> OutputMode.HDR
			wideColor -> OutputMode.WIDE_COLOR
			else -> OutputMode.ORDINARY
		}

	/**
	 * The mode the window is asked for. [hdrAvailable]: the display reports an HDR/SDR ratio
	 * (`Display.isHdrSdrRatioAvailable`). Without it the platform turns an HDR request into a wide colour one
	 * (`ViewRootImpl.updateColorModeIfNeeded`), which an image that is not in a wide colour space has no use for.
	 * A wide colour request on a screen without a wide gamut is ignored by the platform.
	 */
	fun windowMode(hdrAvailable: Boolean): OutputMode = when {
		hdr && hdrAvailable -> OutputMode.HDR
		wideColor -> OutputMode.WIDE_COLOR
		else -> OutputMode.ORDINARY
	}

	companion object {

		val ORDINARY = PageOutput(hdr = false, wideColor = false)
	}
}

/**
 * Decides the output of a page so that the picture never changes brightness or colour when the tiles replace the
 * preview: a tile without the gain map would show the dull base image where the preview showed bright highlights, an
 * sRGB tile would be less saturated than a wide-gamut preview. So a page is shown in a mode only when the preview and
 * every tile it will draw carry what that mode shows. Free of Android types, so that it can be unit tested.
 */
internal object OutputModeRule {

	/** Gain maps and the window's HDR mode for them. */
	const val HDR_API = 34

	/** The first API level whose window takes a colour mode change while it is shown; earlier ones only at creation. */
	const val WIDE_COLOR_API = 29

	/**
	 * Workaround: ZoomImage 1.7.0 turns its own tiles (JPEG, PNG, WebP with an EXIF orientation) into a new sRGB bitmap
	 * and drops the gain map, so a turned photo with a gain map is shown without HDR. Set to true with the ZoomImage
	 * release that contains panpf/zoomimage#128, which carries the gain map through the turn. Its tiles stay sRGB,
	 * so the HDR mode then applies to such photos only when the preview is not in a wide colour space.
	 */
	const val ZOOMIMAGE_TURN_KEEPS_GAINMAP = false

	/**
	 * [apiLevel]: the device's API level. [previewGainmap], [previewWideGamut]: what the decoded preview bitmap carries.
	 * [tiles]: who turns the page's tiles, or null when the page has no tiles. The tiles of a format come from the same
	 * platform decoders as its preview, so they carry a gain map and a colour space exactly where the preview does,
	 * unless their turn loses them.
	 */
	fun decide(apiLevel: Int, previewGainmap: Boolean, previewWideGamut: Boolean, tiles: TileTurn?): PageOutput {
		val tilesKeepColour = when (tiles) {
			null, TileTurn.NONE, TileTurn.PLATFORM -> true
			TileTurn.ZOOMIMAGE -> false
		}
		val tilesKeepGainmap = when (tiles) {
			null, TileTurn.NONE, TileTurn.PLATFORM -> true
			TileTurn.ZOOMIMAGE -> ZOOMIMAGE_TURN_KEEPS_GAINMAP
		}
		val wideColor = apiLevel >= WIDE_COLOR_API && previewWideGamut && tilesKeepColour
		val hdr = apiLevel >= HDR_API && previewGainmap && tilesKeepGainmap && (!previewWideGamut || tilesKeepColour)
		return PageOutput(hdr, wideColor)
	}

	/**
	 * Who turns the tiles: HEIF tiles are turned by [HeifRegionDecoder] by the container rotation ([heifOrientation],
	 * never null for a HEIF with tiles), all others by ZoomImage by the EXIF orientation, which is read only here.
	 */
	fun tileTurn(heifOrientation: Int?, exifOrientation: () -> Int): TileTurn = when {
		heifOrientation != null -> if (heifOrientation == 1) TileTurn.NONE else TileTurn.PLATFORM
		exifOrientation() in 2..8 -> TileTurn.ZOOMIMAGE
		else -> TileTurn.NONE
	}
}
