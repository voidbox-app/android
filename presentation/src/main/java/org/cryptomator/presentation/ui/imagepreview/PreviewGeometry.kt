package org.cryptomator.presentation.ui.imagepreview

import kotlin.math.max
import kotlin.math.roundToInt

internal data class PixelSize(val width: Int, val height: Int) {

	fun isSmallerThan(other: PixelSize): Boolean = width < other.width && height < other.height
}

/**
 * Sizes of the preview bitmap and the decisions about tiles, kept free of Android types so that they can be unit
 * tested. Orientation values are the eight EXIF orientations.
 */
internal object PreviewGeometry {

	/** The largest size with the aspect ratio of [size] that fits into [box]; never larger than [size]. */
	fun fitInside(size: PixelSize, box: PixelSize): PixelSize {
		val scale = minOf(1.0, box.width.toDouble() / size.width, box.height.toDouble() / size.height)
		if (scale >= 1.0) {
			return size
		}
		return PixelSize(max(1, (size.width * scale).roundToInt()), max(1, (size.height * scale).roundToInt()))
	}

	/**
	 * The box the preview is fitted into. Formats with sharp tiles need no more than the screen; the others get no
	 * tiles, so their preview fits a square of the screen's long side to stay sharp at fit in both orientations.
	 */
	fun previewBox(screen: PixelSize, tilesSupported: Boolean): PixelSize {
		if (tilesSupported) {
			return screen
		}
		val side = max(screen.width, screen.height)
		return PixelSize(side, side)
	}

	/** The largest power of two that still decodes at least [target] pixels in both sides out of [raw]. */
	fun sampleSize(raw: PixelSize, target: PixelSize): Int {
		val targetWidth = max(1, target.width)
		val targetHeight = max(1, target.height)
		var sample = 1
		while (raw.width / (sample * 2) >= targetWidth && raw.height / (sample * 2) >= targetHeight) {
			sample *= 2
		}
		return sample
	}

	/**
	 * Whether the page gets sharp tiles: the platform region decoder must read the format (the rule of ZoomImage's
	 * `AndroidRegionDecoder.Factory`, narrowed to the formats `BitmapRegionDecoder` documents), and a HEIF needs its
	 * container rotation ([heifOrientation]), which its tiles are turned by. Animated images get no tiles: they show
	 * their first frame as a still preview. AVIF gets no tiles, because its preview can be mirrored by the container
	 * and no platform read reports that mirror.
	 */
	fun tilesSupported(mimeType: String?, animated: Boolean, heifOrientation: Int?): Boolean {
		if (animated) {
			return false
		}
		return when (mimeType?.lowercase()) {
			"image/jpeg", "image/png", "image/webp" -> true
			"image/heic", "image/heif" -> heifOrientation != null
			else -> false
		}
	}

	fun isHeif(mimeType: String?): Boolean = mimeType?.lowercase().let { it == "image/heic" || it == "image/heif" }

	/**
	 * The EXIF orientation for the platform's image rotation of a HEIF (clockwise degrees, which the platform derives
	 * from the counter-clockwise `irot` angle), or null when it is absent or not one of the four turns. The same
	 * mapping as the platform HEIF decoder (`SkHeifCodec`: 90 -> right-top = 6, 180 -> 3, 270 -> 8).
	 */
	fun orientationForRotation(rotation: String?): Int? = when (rotation?.trim()) {
		"0" -> 1
		"90" -> 6
		"180" -> 3
		"270" -> 8
		else -> null
	}

	/**
	 * Whether a file has to skip the first preview path (`ImageDecoder`) so that its preview is turned the way the
	 * sharp tiles are. `ImageDecoder` applies the EXIF orientation itself to JPEG and WebP, but draws a PNG as stored,
	 * also when the PNG has an `eXIf` chunk, while ZoomImage turns the PNG's tiles. Such a PNG goes to the second
	 * path. [orientation] is read only for PNG.
	 */
	fun leaveToSecondPath(mimeType: String?, orientation: () -> Int): Boolean = mimeType?.lowercase() == "image/png" && orientation() in 2..8
}
