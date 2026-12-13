package org.cryptomator.presentation.ui.imagepreview

import kotlin.math.max
import kotlin.math.roundToInt

internal data class PixelSize(val width: Int, val height: Int) {

	fun isSmallerThan(other: PixelSize): Boolean = width < other.width && height < other.height
}

/**
 * Sizes and transformations of the preview bitmap, kept free of Android types so that they can be unit tested.
 * Orientation values are the eight EXIF orientations; anything else means "as stored".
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
	 * Whether the platform region decoder behind the sharp tiles reads this format: the rule of ZoomImage's
	 * `AndroidRegionDecoder.Factory`, narrowed to the formats `BitmapRegionDecoder` documents. Animated images get
	 * no tiles: they show their first frame as a still preview. AVIF gets no tiles on any API level, because its
	 * preview can be mirrored by the container and tiles could not be made to agree with it (see [HeifTiles]).
	 */
	fun tilesSupported(mimeType: String?, animated: Boolean, sdkInt: Int): Boolean {
		if (animated) {
			return false
		}
		return when (mimeType?.lowercase()) {
			"image/jpeg", "image/png", "image/webp" -> true
			"image/heic", "image/heif" -> sdkInt >= 27
			else -> false
		}
	}

	/**
	 * Whether a file has to skip the first preview path (`ImageDecoder`) so that its preview is turned the way the
	 * sharp tiles are. The tiles always follow the EXIF orientation read by androidx `ExifInterface`. `ImageDecoder`
	 * applies that orientation itself to JPEG and WebP, but draws a PNG as stored, also when the PNG has an `eXIf`
	 * chunk. Such a PNG goes to the second path, which turns the preview with the same reader the tiles use.
	 * HEIC and AVIF stay on the first path. [orientation] is read only for PNG.
	 */
	fun leaveToSecondPath(mimeType: String?, orientation: () -> Int): Boolean = mimeType?.lowercase() == "image/png" && changesPixels(orientation())

	fun swapsSides(orientation: Int): Boolean = orientation in 5..8

	fun changesPixels(orientation: Int): Boolean = orientation in 2..8

	/** The size of the image as displayed, for an image stored with [raw] size and the EXIF [orientation]. */
	fun orientedSize(raw: PixelSize, orientation: Int): PixelSize = if (swapsSides(orientation)) PixelSize(raw.height, raw.width) else raw

	/**
	 * The affine transform from a stored bitmap of size [raw] to the displayed preview: first scaled by
	 * [scaleX] / [scaleY], then turned and mirrored as the EXIF [orientation] says, then moved so that the result
	 * starts at 0, 0. Returned as the nine values of `android.graphics.Matrix.setValues`.
	 */
	fun previewMatrix(raw: PixelSize, orientation: Int, scaleX: Float, scaleY: Float): FloatArray {
		// (x, y) -> (a * x + b * y, c * x + d * y) in stored pixels, y pointing down
		val (a, b, c, d) = when (orientation) {
			2 -> listOf(-1, 0, 0, 1) // mirror horizontally
			3 -> listOf(-1, 0, 0, -1) // turn 180
			4 -> listOf(1, 0, 0, -1) // mirror vertically
			5 -> listOf(0, 1, 1, 0) // transpose
			6 -> listOf(0, -1, 1, 0) // turn 90 clockwise
			7 -> listOf(0, -1, -1, 0) // transverse
			8 -> listOf(0, 1, -1, 0) // turn 90 counter-clockwise
			else -> listOf(1, 0, 0, 1)
		}
		val scaleX0 = a * scaleX
		val skewX = b * scaleY
		val skewY = c * scaleX
		val scaleY0 = d * scaleY
		val corners = listOf(0f to 0f, raw.width.toFloat() to 0f, 0f to raw.height.toFloat(), raw.width.toFloat() to raw.height.toFloat())
		val minX = corners.minOf { (x, y) -> scaleX0 * x + skewX * y }
		val minY = corners.minOf { (x, y) -> skewY * x + scaleY0 * y }
		return floatArrayOf(scaleX0, skewX, -minX, skewY, scaleY0, -minY, 0f, 0f, 1f)
	}
}
