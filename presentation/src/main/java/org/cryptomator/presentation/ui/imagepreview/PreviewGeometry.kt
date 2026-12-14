package org.cryptomator.presentation.ui.imagepreview

import kotlin.math.ceil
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

	/**
	 * Whether an animated image is played rather than shown as its first frame. Both are needed:
	 * - its file takes at most 1/[ANIMATION_HEAP_SHARE] of the app's heap limit ([heapLimit], `Runtime.maxMemory()`):
	 *   the whole file stays in the Java heap while the animation lives, on up to three pager pages at once. A
	 *   [fileLength] of -1 (not known) is refused, and so is one a single buffer cannot hold;
	 * - its own [size] fits [box], the preview box of images without tiles, unscaled: a scaled animation lets the
	 *   decoder keep buffers of the declared size (Skia `SkWuffsCodec` two-pass decode for GIF), which a small file
	 *   can make huge.
	 */
	fun animationPlays(fileLength: Long, heapLimit: Long, size: PixelSize, box: PixelSize): Boolean =
		fileLength in 0..minOf(heapLimit / ANIMATION_HEAP_SHARE, Int.MAX_VALUE.toLong()) && size.width in 1..box.width && size.height in 1..box.height

	const val ANIMATION_HEAP_SHARE = 8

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
	 * container rotation ([heifOrientation]), which its tiles are turned by. Animated images get no tiles: they play
	 * as one drawable, or show their first frame where they cannot play. AVIF gets no tiles, because its preview can
	 * be mirrored by the container and no platform read reports that mirror. An image of [original] size whose
	 * tiles would grow past [MAX_TILE_PIXELS] gets no tiles either (see [largestTilePixels]). Nor does the reduced
	 * copy the person chose on the placeholder of a heavy image ([compressed]): it takes the preview box of images
	 * without tiles, and zooming only enlarges it, at no further memory.
	 */
	fun tilesSupported(mimeType: String?, animated: Boolean, heifOrientation: Int?, original: PixelSize, compressed: Boolean): Boolean {
		if (compressed || animated || largestTilePixels(original) > MAX_TILE_PIXELS) {
			return false
		}
		return when (mimeType?.lowercase()) {
			"image/jpeg", "image/png", "image/webp" -> true
			"image/heic", "image/heif" -> heifOrientation != null
			else -> false
		}
	}

	/**
	 * Workaround: the pixels of ZoomImage's largest tile at sample size 1 once its grid is capped. ZoomImage 1.7.0
	 * limits the grid to 50 tiles on the longer side and the aspect ratio's share of 50 on the shorter one, but not the
	 * tile's size, and its functions for this are internal. This mirrors `calculateMaxGridSize(imageSize, 50)` and the
	 * tile size of `calculateTiles` in `tile_manages.kt` (same Float arithmetic). Below the cap a tile is at most half
	 * the view (`calculatePreferredTileSize`), so this bounds every tile of the image. Re-check against those functions
	 * on every ZoomImage upgrade.
	 */
	fun largestTilePixels(original: PixelSize): Long {
		if (original.width <= 0 || original.height <= 0) {
			return 0
		}
		val gridX: Int
		val gridY: Int
		if (original.width > original.height) {
			gridX = MAX_GRID_TILES
			gridY = (original.height / original.width.toFloat() * MAX_GRID_TILES).roundToInt().coerceAtLeast(1)
		} else {
			gridX = (original.width / original.height.toFloat() * MAX_GRID_TILES).roundToInt().coerceAtLeast(1)
			gridY = MAX_GRID_TILES
		}
		val tileWidth = ceil(original.width.toFloat() / gridX).toInt().coerceIn(1, original.width)
		val tileHeight = ceil(original.height.toFloat() / gridY).toInt().coerceIn(1, original.height)
		return tileWidth.toLong() * tileHeight
	}

	private const val MAX_GRID_TILES = 50

	/**
	 * 2048 x 2048: a tile of 16 MiB in ARGB_8888 and 32 MiB in RGBA_F16, far below the 100 MiB a hardware canvas
	 * refuses to draw, also with the two tiles ZoomImage decodes at once. A square image keeps its tiles up to
	 * 102 400 pixels per side.
	 */
	const val MAX_TILE_PIXELS = 2048L * 2048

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
