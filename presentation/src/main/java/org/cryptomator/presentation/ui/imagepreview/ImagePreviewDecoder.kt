package org.cryptomator.presentation.ui.imagepreview

import android.content.ContentResolver
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import com.github.panpf.zoomimage.subsampling.internal.ExifOrientationHelper
import com.github.panpf.zoomimage.util.IntSizeCompat
import java.io.FileDescriptor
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
 * [PreviewGeometry.leaveToSecondPath]). Never RGB_565; the EXIF orientation is applied (for HEIF the container
 * rotation alone, as the platform applies it); a cut-off file shows the part that decoded. Every failure ends in
 * null and is not reported further.
 */
internal class ImagePreviewDecoder {

	/** [heifOrientation] is the container rotation of a HEIF, read once here and handed to its tiles. */
	class Preview(val bitmap: Bitmap, val original: PixelSize, val tiles: Boolean, val heifOrientation: Int?)

	fun decode(input: ImageInput, screen: PixelSize, isCancelled: () -> Boolean): Preview? {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			decodeWithImageDecoder(input, screen, isCancelled)?.let { return it }
		}
		if (isCancelled()) {
			return null
		}
		return decodeWithBitmapFactory(input, screen, isCancelled)
	}

	@RequiresApi(Build.VERSION_CODES.P)
	private fun decodeWithImageDecoder(input: ImageInput, screen: PixelSize, isCancelled: () -> Boolean): Preview? {
		return try {
			var original = PixelSize(0, 0)
			var tilesSupported = false
			var heifOrientation: Int? = null
			val bitmap = ImageDecoder.decodeBitmap(input.decoderSource()) { decoder, info, _ ->
				if (isCancelled()) {
					throw CancellationException()
				}
				// a PNG with an EXIF orientation would be drawn as stored here, while its tiles are turned
				if (PreviewGeometry.leaveToSecondPath(info.mimeType) { readExifOrientation(input::openStream) }) {
					throw LeftToSecondPath()
				}
				// info.size is already turned: ImageDecoder applies the EXIF orientation (JPEG, WebP) and the HEIF
				// container rotation itself
				original = PixelSize(info.size.width, info.size.height)
				heifOrientation = if (PreviewGeometry.isHeif(info.mimeType)) readHeifOrientationOrNull(input) else null
				tilesSupported = PreviewGeometry.tilesSupported(info.mimeType, info.isAnimated, heifOrientation)
				val target = PreviewGeometry.fitInside(original, PreviewGeometry.previewBox(screen, tilesSupported))
				if (target != original) {
					decoder.setTargetSize(target.width, target.height)
				}
				// software pixels, the same kind of bitmap as the second path gives: a hardware bitmap cannot be drawn
				// on a software canvas. The default memory policy picks ARGB_8888 (RGBA_F16 for deep colour), never
				// RGB_565.
				decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
				decoder.setOnPartialImageListener { true }
			}
			toPreview(bitmap, original, tilesSupported, heifOrientation, isCancelled)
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
			val raw = IntSizeCompat(bounds.outWidth, bounds.outHeight)
			// BitmapFactory never applies an orientation, so it is applied here for every format, with the helper
			// ZoomImage turns its tiles with. HEIF turns by the container rotation alone, as on the first path; if
			// that cannot be read it is drawn as stored and gets no tiles.
			val heif = PreviewGeometry.isHeif(bounds.outMimeType)
			val heifOrientation = if (heif) readHeifOrientationOrNull(input) else null
			val orientation = ExifOrientationHelper(if (heif) heifOrientation ?: ExifInterface.ORIENTATION_NORMAL else readExifOrientation(input::openStream))
			val original = orientation.applyToSize(raw).toPixelSize()
			val tilesSupported = PreviewGeometry.tilesSupported(bounds.outMimeType, animated = false, heifOrientation)
			val target = PreviewGeometry.fitInside(original, PreviewGeometry.previewBox(screen, tilesSupported))
			val rawTarget = orientation.applyToSize(IntSizeCompat(target.width, target.height), reverse = true).toPixelSize()
			if (isCancelled()) {
				return null
			}
			val options = BitmapFactory.Options().apply {
				inSampleSize = PreviewGeometry.sampleSize(raw.toPixelSize(), rawTarget)
				inPreferredConfig = Bitmap.Config.ARGB_8888
			}
			decoded = input.openStream().use { BitmapFactory.decodeStream(it, null, options) } ?: return null
			decoded = replace(decoded, Bitmap.createScaledBitmap(decoded, rawTarget.width, rawTarget.height, true))
			val preview = replace(decoded, orientation.applyToBitmap(decoded))
			decoded = null
			toPreview(preview, original, tilesSupported, heifOrientation, isCancelled)
		} catch (e: Throwable) {
			decoded?.recycle()
			null
		}
	}

	/** Recycles [old] when [new] is a different bitmap. */
	private fun replace(old: Bitmap, new: Bitmap): Bitmap {
		if (new !== old) {
			old.recycle()
		}
		return new
	}

	private fun toPreview(bitmap: Bitmap, original: PixelSize, tilesSupported: Boolean, heifOrientation: Int?, isCancelled: () -> Boolean): Preview? {
		if (isCancelled()) {
			bitmap.recycle()
			return null
		}
		val tiles = tilesSupported && PixelSize(bitmap.width, bitmap.height).isSmallerThan(original)
		return Preview(bitmap, original, tiles, heifOrientation)
	}

	private fun readHeifOrientationOrNull(input: ImageInput): Int? = try {
		readHeifOrientation(input::openDescriptor)
	} catch (e: Throwable) {
		null
	}

	private fun IntSizeCompat.toPixelSize() = PixelSize(width, height)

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

/**
 * The orientation of a HEIF from its container rotation alone: the value the platform HEIF decoder turns by. The
 * EXIF tag is not read; the platform decoder ignores it. Throws when the rotation cannot be read or is absent.
 */
internal fun readHeifOrientation(open: () -> ParcelFileDescriptor): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
	PreviewGeometry.orientationForRotation(readContainerRotation(open)) ?: throw IOException()
} else {
	throw IOException()
}

/**
 * `MediaMetadataRetriever`'s image rotation, read through a data source over the app's own read-only descriptor.
 * The retriever gets neither the descriptor nor a name of the file. Retriever, data source and descriptor are
 * freed before this returns, on every path.
 */
@RequiresApi(Build.VERSION_CODES.P)
private fun readContainerRotation(open: () -> ParcelFileDescriptor): String? = open().use { descriptor ->
	// statSize is -1 for anything that is not a regular file
	val size = descriptor.statSize
	if (size < 0) {
		throw IOException()
	}
	val source = DescriptorDataSource(descriptor.fileDescriptor, size)
	val retriever = MediaMetadataRetriever()
	try {
		retriever.setDataSource(source)
		retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_IMAGE_ROTATION)
	} finally {
		// release() on every API level; close() exists only from API 29 and calls it
		try {
			retriever.release()
		} catch (e: Exception) {
			// nothing to do: the retriever is dropped either way
		}
		source.close()
	}
}

/**
 * Positional reads of a regular file for the retriever, which calls in on binder threads. After [close] every read
 * ends; the descriptor stays owned by the caller, who closes it after this.
 */
private class DescriptorDataSource(private val descriptor: FileDescriptor, private val size: Long) : MediaDataSource() {

	private val lock = Any()
	private var closed = false

	override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
		synchronized(lock) {
			if (closed || position < 0 || position >= this.size) {
				return -1
			}
			if (size <= 0) {
				return 0
			}
			return try {
				Os.pread(descriptor, buffer, offset, size, position)
			} catch (e: ErrnoException) {
				-1
			}
		}
	}

	override fun getSize(): Long = size

	override fun close() {
		synchronized(lock) {
			closed = true
		}
	}
}
