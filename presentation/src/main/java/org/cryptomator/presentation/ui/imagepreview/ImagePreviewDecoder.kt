package org.cryptomator.presentation.ui.imagepreview

import android.content.ContentResolver
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException

/**
 * Where a page reads its encoded image from. Platform exception texts carry the URI, so nothing that comes out of
 * these streams or decoders is ever logged or shown.
 */
internal class ImageInput(private val contentResolver: ContentResolver, private val uri: Uri) {

	fun openStream(): InputStream = contentResolver.openInputStream(uri) ?: throw IOException()

	fun openDescriptor(): ParcelFileDescriptor = contentResolver.openFileDescriptor(uri, "r") ?: throw IOException()

	/**
	 * `ImageDecoder` puts its source's `toString()` into `DecodeException` and, while a system trace records,
	 * into the trace. The source made from a URI prints the URI; from Android 12 on the decoder gets a source
	 * that prints nothing about the file.
	 */
	@RequiresApi(Build.VERSION_CODES.P)
	fun decoderSource(): ImageDecoder.Source = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
		ImageDecoder.createSource(DescriptorOpener())
	} else {
		ImageDecoder.createSource(contentResolver, uri)
	}

	override fun toString(): String = "ImageInput"

	private inner class DescriptorOpener : Callable<AssetFileDescriptor> {

		override fun call(): AssetFileDescriptor = contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IOException()

		override fun toString(): String = "ImageInput"
	}
}

/**
 * Decodes the preview a page shows at fit: `ImageDecoder` first (Android 9 and later), `BitmapFactory` when that
 * refuses (some large progressive JPEGs), on Android 8, and for a PNG with an EXIF orientation (see
 * [PreviewGeometry.leaveToSecondPath]). Always 32-bit colour, EXIF orientation applied (for HEIF the container
 * rotation alone, as the platform applies it), a cut-off file shows the part that decoded. Every failure ends in
 * null and is not reported further.
 */
internal class ImagePreviewDecoder {

	class Preview(val bitmap: Bitmap, val original: PixelSize, val tiles: Boolean)

	fun decode(input: ImageInput, screen: PixelSize, isCancelled: () -> Boolean): Preview? {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			decodeWithImageDecoder(input, screen, isCancelled)?.let { return it }
		}
		if (isCancelled()) {
			return null
		}
		// the second path; a decision whether to run it at once belongs here
		return decodeWithBitmapFactory(input, screen, isCancelled)
	}

	@RequiresApi(Build.VERSION_CODES.P)
	private fun decodeWithImageDecoder(input: ImageInput, screen: PixelSize, isCancelled: () -> Boolean): Preview? {
		return try {
			var original = PixelSize(0, 0)
			var tilesSupported = false
			val bitmap = ImageDecoder.decodeBitmap(input.decoderSource()) { decoder, info, _ ->
				if (isCancelled()) {
					throw CancellationException()
				}
				// a PNG with an EXIF orientation would be drawn as stored here, while its tiles are turned
				if (PreviewGeometry.leaveToSecondPath(info.mimeType) { readExifOrientation(input::openStream) }) {
					throw LeftToSecondPath()
				}
				// info.size is already turned by the EXIF orientation, which ImageDecoder applies itself (JPEG, WebP)
				original = PixelSize(info.size.width, info.size.height)
				tilesSupported = PreviewGeometry.tilesSupported(info.mimeType, info.isAnimated, Build.VERSION.SDK_INT)
				val target = PreviewGeometry.fitInside(original, PreviewGeometry.previewBox(screen, tilesSupported))
				if (target != original) {
					decoder.setTargetSize(target.width, target.height)
				}
				// software pixels in ARGB_8888 (or RGBA_F16 for deep colour); the default size policy never picks RGB_565
				decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
				decoder.setOnPartialImageListener { true }
			}
			toPreview(bitmap, original, tilesSupported, isCancelled)
		} catch (e: Throwable) {
			null
		}
	}

	private fun decodeWithBitmapFactory(input: ImageInput, screen: PixelSize, isCancelled: () -> Boolean): Preview? {
		var decoded: Bitmap? = null
		return try {
			val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
			input.openStream().use { BitmapFactory.decodeStream(it, null, bounds) }
			if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
				return null
			}
			val raw = PixelSize(bounds.outWidth, bounds.outHeight)
			// BitmapFactory never applies an orientation, so it is applied here for every format. HEIF turns by the
			// container rotation alone, as on the first path and in its tiles; if that cannot be read it is drawn as
			// stored and gets no tiles.
			val heif = HeifTiles.isHeifMimeType(bounds.outMimeType)
			val heifOrientation = if (heif) readHeifOrientationOrNull(input) else null
			val orientation = if (heif) heifOrientation ?: ExifInterface.ORIENTATION_NORMAL else readExifOrientation(input::openStream)
			val original = PreviewGeometry.orientedSize(raw, orientation)
			val tilesSupported = PreviewGeometry.tilesSupported(bounds.outMimeType, animated = false, Build.VERSION.SDK_INT) && (!heif || heifOrientation != null)
			val target = PreviewGeometry.fitInside(original, PreviewGeometry.previewBox(screen, tilesSupported))
			val rawTarget = PreviewGeometry.orientedSize(target, orientation)
			if (isCancelled()) {
				return null
			}
			val options = BitmapFactory.Options().apply {
				inSampleSize = PreviewGeometry.sampleSize(raw, rawTarget)
				inPreferredConfig = Bitmap.Config.ARGB_8888
			}
			decoded = input.openStream().use { BitmapFactory.decodeStream(it, null, options) } ?: return null
			val preview = scaleAndOrient(decoded, rawTarget, orientation)
			decoded = null
			toPreview(preview, original, tilesSupported, isCancelled)
		} catch (e: Throwable) {
			decoded?.recycle()
			null
		}
	}

	/** One pass to the exact target size and the EXIF orientation; the source bitmap is recycled when a new one is made. */
	private fun scaleAndOrient(decoded: Bitmap, rawTarget: PixelSize, orientation: Int): Bitmap {
		val decodedSize = PixelSize(decoded.width, decoded.height)
		if (decodedSize == rawTarget && !PreviewGeometry.changesPixels(orientation)) {
			return decoded
		}
		val matrix = Matrix().apply {
			setValues(PreviewGeometry.previewMatrix(decodedSize, orientation, rawTarget.width / decodedSize.width.toFloat(), rawTarget.height / decodedSize.height.toFloat()))
		}
		val result = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
		if (result !== decoded) {
			decoded.recycle()
		}
		return result
	}

	private fun toPreview(bitmap: Bitmap, original: PixelSize, tilesSupported: Boolean, isCancelled: () -> Boolean): Preview? {
		if (isCancelled()) {
			bitmap.recycle()
			return null
		}
		val tiles = tilesSupported && PixelSize(bitmap.width, bitmap.height).isSmallerThan(original)
		return Preview(bitmap, original, tiles)
	}

	private fun readHeifOrientationOrNull(input: ImageInput): Int? = try {
		readHeifOrientation(input::openDescriptor)
	} catch (e: Throwable) {
		null
	}

	/** Ends the first path without a result, so that [decode] goes on with the second one. */
	private class LeftToSecondPath : Exception()
}

/**
 * The EXIF orientation, read with the same reader and version ZoomImage turns its tiles with, so preview and tiles
 * agree. The reader gets only a stream, nothing that names the file. Any failure, and a file without the tag (for
 * which the reader reports 0, "undefined"), counts as "as stored": 1. ZoomImage draws 0 and 1 alike.
 */
internal fun readExifOrientation(open: () -> InputStream): Int = try {
	open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
		.takeIf { it in 1..8 } ?: ExifInterface.ORIENTATION_NORMAL
} catch (e: Throwable) {
	ExifInterface.ORIENTATION_NORMAL
}
