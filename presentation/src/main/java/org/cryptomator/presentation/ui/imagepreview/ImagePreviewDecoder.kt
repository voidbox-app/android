package org.cryptomator.presentation.ui.imagepreview

import android.content.ContentResolver
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.Animatable
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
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
import java.nio.ByteBuffer
import java.nio.channels.ReadableByteChannel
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
	 * The whole file in memory, for an animation, or null without reading it when [admit] refuses the file's length
	 * (-1 when it is not known). An `AnimatedImageDrawable` reads its frames from its source for as long as it lives
	 * and has no way to close it: made from a descriptor, it keeps that descriptor, and the native decoder a duplicate
	 * of it, until the drawable is garbage collected (AOSP `AnimatedImageDrawable.State`, `ImageDecoder.cpp`
	 * `nCreateFd`). Made from this buffer it holds nothing open on the file: the descriptor is closed here, before
	 * decoding starts. A direct buffer is read by the native decoder in place (`ByteBufferStreamAdaptor.cpp`), so the
	 * file is in memory once.
	 */
	fun readAll(admit: (length: Long) -> Boolean): ByteBuffer? {
		val descriptor = openDescriptor()
		return ParcelFileDescriptor.AutoCloseInputStream(descriptor).use {
			val length = descriptor.statSize
			if (admit(length)) readIntoDirectBuffer(it.channel, length.toInt()) else null
		}
	}

	/**
	 * `ImageDecoder` puts its source's `toString()` into `DecodeException` and, while a system trace records,
	 * into the trace. The source made from a URI prints the URI; from API 31 on the decoder gets a source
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
 * Reads [size] bytes, or up to the end of [channel] if that comes first, into a new direct buffer ready to be read.
 * A channel may deliver less than asked for in one read, so it is read until the buffer is full or the input ends.
 */
internal fun readIntoDirectBuffer(channel: ReadableByteChannel, size: Int): ByteBuffer {
	val buffer = ByteBuffer.allocateDirect(size)
	while (buffer.hasRemaining() && channel.read(buffer) >= 0) {
		// read on until the buffer is full or the input ends
	}
	buffer.flip()
	return buffer
}

/**
 * Decodes the preview a page shows at fit: `ImageDecoder` first (API 28 and later), `BitmapFactory` when that
 * refuses (some large progressive JPEGs), below API 28, and for a PNG with an EXIF orientation (see
 * [PreviewGeometry.leaveToSecondPath]). Never RGB_565; the EXIF orientation is applied (for HEIF the container
 * rotation alone, as the platform applies it); a cut-off file shows the part that decoded. An image the platform
 * reports as animated is decoded as a [Preview.Animation] on the first path; the second path shows its first frame.
 * Before any pixel is decoded, [HeavyImageRule] decides from the header whether the image is heavy (see [decode]).
 * Every failure ends in null and is not reported further.
 */
internal class ImagePreviewDecoder {

	sealed class Preview(val original: PixelSize) {

		/**
		 * [heifOrientation] is the container rotation of a HEIF, read once here and handed to its tiles. [output] is what
		 * [OutputModeRule] decided for this preview and its tiles; [tileTurn] the turn it decided with, null when the page
		 * has no tiles or the preview carries neither a gain map nor a wide colour space (then the turn changes nothing).
		 */
		class Still(val bitmap: Bitmap, original: PixelSize, val tiles: Boolean, val heifOrientation: Int?, val output: PageOutput, val tileTurn: TileTurn?) : Preview(original)

		/**
		 * An `AnimatedImageDrawable`, typed by what the page uses of it, so that the page needs no API level check. It
		 * plays from the file's bytes in memory ([ImageInput.readAll]) and holds nothing open on the file. The platform
		 * gives it no way to free its memory early: frames and bytes go when the drawable is garbage collected.
		 */
		class Animation(val drawable: Drawable, val animatable: Animatable, original: PixelSize) : Preview(original)

		/**
		 * Not decoded: [HeavyImageRule] found the decode heavy. Holds nothing of the image but its size and its
		 * [fileLength] (-1 when not known). [tooLarge]: the decode is too large for the device
		 * ([HeavyOutcome.TOO_LARGE]).
		 */
		class Heavy(original: PixelSize, val fileLength: Long, val tooLarge: Boolean) : Preview(original)
	}

	/**
	 * The header is read first (`BitmapFactory` bounds and [EncodedHeader]), and [HeavyImageRule] decides with the
	 * device's [memory]. A heavy image gives a [Preview.Heavy] without decoding, unless the person made a [choice] on
	 * its placeholder. Then it is decoded on the usual paths: [HeavyChoice.ORIGINAL] like any other image,
	 * [HeavyChoice.COMPRESSED] without tiles (see [PreviewGeometry.tilesSupported]).
	 */
	fun decode(input: ImageInput, screen: PixelSize, choice: HeavyChoice?, memory: () -> DeviceMemory, isCancelled: () -> Boolean): Preview? {
		val bounds = readBounds(input)
		if (isCancelled()) {
			return null
		}
		if (bounds != null && choice == null) {
			val outcome = heavyOutcome(input, bounds, screen, memory())
			if (outcome != HeavyOutcome.DECODE) {
				return heavyPreview(input, bounds, outcome)
			}
		}
		val compressed = choice == HeavyChoice.COMPRESSED
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			decodeWithImageDecoder(input, screen, compressed, isCancelled)?.let { return it }
		}
		if (isCancelled() || bounds == null) {
			return null
		}
		return decodeWithBitmapFactory(input, bounds, screen, compressed, isCancelled)
	}

	/** Type and stored size from the header alone, or null when the platform cannot read them. */
	private fun readBounds(input: ImageInput): Bounds? = try {
		val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		input.openStream().use { BitmapFactory.decodeStream(it, null, options) }
		if (options.outWidth > 0 && options.outHeight > 0) Bounds(options.outMimeType, PixelSize(options.outWidth, options.outHeight)) else null
	} catch (e: Throwable) {
		null
	}

	/**
	 * Judged against the preview box of images without tiles, the larger one, so that no HEIF rotation is read here.
	 * The header facts are read only when the size can be heavy at all.
	 */
	private fun heavyOutcome(input: ImageInput, bounds: Bounds, screen: PixelSize, memory: DeviceMemory): HeavyOutcome {
		val box = PreviewGeometry.previewBox(screen, tilesSupported = false)
		// DEEP_FULL_FRAME is the heaviest layout: when even it is light, no header fact can change the outcome
		if (HeavyImageRule.decide(DecodeLayout.DEEP_FULL_FRAME, bounds.stored, box, memory) == HeavyOutcome.DECODE) {
			return HeavyOutcome.DECODE
		}
		val layout = HeavyImageRule.layoutOf(bounds.mimeType) { format -> readHeaderLayout(input, format) }
		return HeavyImageRule.decide(layout, bounds.stored, box, memory)
	}

	private fun readHeaderLayout(input: ImageInput, format: ScannedFormat): DecodeLayout? = try {
		input.openStream().buffered(HEADER_READ_BUFFER).use { EncodedHeader.layout(format, it) }
	} catch (e: Throwable) {
		null
	}

	/** The size as the page would show it, turned as the second path turns it, and the file's length. */
	private fun heavyPreview(input: ImageInput, bounds: Bounds, outcome: HeavyOutcome): Preview.Heavy {
		val orientation = readOrientation(input, bounds.mimeType)
		val original = orientation.helper.applyToSize(IntSizeCompat(bounds.stored.width, bounds.stored.height)).toPixelSize()
		val fileLength = try {
			input.openDescriptor().use { it.statSize }
		} catch (e: Throwable) {
			-1L
		}
		return Preview.Heavy(original, fileLength, tooLarge = outcome == HeavyOutcome.TOO_LARGE)
	}

	/**
	 * An animation that is not played (refused by [PreviewGeometry.animationPlays], or the drawable cannot be made, for
	 * example because its first frame does not decode) is shown as a still image: its first frame, as the platform
	 * decodes it into a bitmap.
	 */
	@RequiresApi(Build.VERSION_CODES.P)
	private fun decodeWithImageDecoder(input: ImageInput, screen: PixelSize, compressed: Boolean, isCancelled: () -> Boolean): Preview? {
		try {
			return decodeStillWithImageDecoder(input, screen, playAnimated = true, compressed, isCancelled)
		} catch (e: Animated) {
			decodeAnimation(input, e.size, screen, isCancelled)?.let { return it }
		} catch (e: Throwable) {
			return null
		}
		return try {
			decodeStillWithImageDecoder(input, screen, playAnimated = false, compressed, isCancelled)
		} catch (e: Throwable) {
			null
		}
	}

	/** Throws [Animated] for an animated image when [playAnimated] is set. */
	@RequiresApi(Build.VERSION_CODES.P)
	private fun decodeStillWithImageDecoder(input: ImageInput, screen: PixelSize, playAnimated: Boolean, compressed: Boolean, isCancelled: () -> Boolean): Preview? {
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
			if (playAnimated && info.isAnimated) {
				throw Animated(PixelSize(info.size.width, info.size.height))
			}
			// info.size is already turned: ImageDecoder applies the EXIF orientation (JPEG, WebP) and the HEIF
			// container rotation itself
			original = PixelSize(info.size.width, info.size.height)
			heifOrientation = if (PreviewGeometry.isHeif(info.mimeType)) readHeifOrientationOrNull(input) else null
			tilesSupported = PreviewGeometry.tilesSupported(info.mimeType, info.isAnimated, heifOrientation, original, compressed)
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
		// the gain map comes with the image's orientation and target size, and the colour space is the encoded one
		// (AOSP hwui ImageDecoder.cpp): the EXIF orientation only matters for who turns the tiles
		return toPreview(bitmap, original, tilesSupported, heifOrientation, { readExifOrientation(input::openStream) }, isCancelled)
	}

	/**
	 * The animation at its own size, never scaled, so null unless [PreviewGeometry.animationPlays] admits the file's
	 * length and [size], the size the still decode reported. Frames are decoded while it plays (AOSP
	 * `AnimatedImageDrawable.cpp`, on its own thread). The allocator does not apply to animations
	 * (`ImageDecoder.checkState`).
	 */
	@RequiresApi(Build.VERSION_CODES.P)
	private fun decodeAnimation(input: ImageInput, size: PixelSize, screen: PixelSize, isCancelled: () -> Boolean): Preview.Animation? {
		return try {
			if (isCancelled()) {
				return null
			}
			val box = PreviewGeometry.previewBox(screen, tilesSupported = false)
			val bytes = input.readAll { length -> PreviewGeometry.animationPlays(length, Runtime.getRuntime().maxMemory(), size, box) } ?: return null
			val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(bytes)) { _, info, _ ->
				if (isCancelled()) {
					throw CancellationException()
				}
				// the file changed since the still decode: a still image would be decoded as a full bitmap, a new size
				// was not admitted
				if (!info.isAnimated || PixelSize(info.size.width, info.size.height) != size) {
					throw IOException()
				}
			}
			val animation = drawable as AnimatedImageDrawable
			if (isCancelled()) null else Preview.Animation(animation, animation, size)
		} catch (e: Throwable) {
			null
		}
	}

	private fun decodeWithBitmapFactory(input: ImageInput, bounds: Bounds, screen: PixelSize, compressed: Boolean, isCancelled: () -> Boolean): Preview? {
		var decoded: Bitmap? = null
		return try {
			val raw = IntSizeCompat(bounds.stored.width, bounds.stored.height)
			val orientation = readOrientation(input, bounds.mimeType)
			val heifOrientation = orientation.heif
			val original = orientation.helper.applyToSize(raw).toPixelSize()
			val tilesSupported = PreviewGeometry.tilesSupported(bounds.mimeType, animated = false, heifOrientation, original, compressed)
			val target = PreviewGeometry.fitInside(original, PreviewGeometry.previewBox(screen, tilesSupported))
			val rawTarget = orientation.helper.applyToSize(IntSizeCompat(target.width, target.height), reverse = true).toPixelSize()
			if (isCancelled()) {
				return null
			}
			val options = BitmapFactory.Options().apply {
				inSampleSize = PreviewGeometry.sampleSize(raw.toPixelSize(), rawTarget)
				inPreferredConfig = Bitmap.Config.ARGB_8888
			}
			decoded = input.openStream().use { BitmapFactory.decodeStream(it, null, options) } ?: return null
			// the decode and both platform calls keep the gain map and the colour space (AOSP Bitmap.java, BitmapFactory.cpp)
			decoded = replace(decoded, Bitmap.createScaledBitmap(decoded, rawTarget.width, rawTarget.height, true))
			val preview = replace(decoded, turnBitmap(orientation.helper, decoded))
			decoded = null
			toPreview(preview, original, tilesSupported, heifOrientation, { orientation.helper.exifOrientation }, isCancelled)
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

	/**
	 * The output is decided from what the preview bitmap really carries, so a preview that lost its gain map on the way
	 * is never shown in HDR. [exifOrientation] is asked only for a page with tiles whose preview carries a gain map or
	 * a wide colour space.
	 */
	private fun toPreview(bitmap: Bitmap, original: PixelSize, tilesSupported: Boolean, heifOrientation: Int?, exifOrientation: () -> Int, isCancelled: () -> Boolean): Preview? {
		if (isCancelled()) {
			bitmap.recycle()
			return null
		}
		val tiles = tilesSupported && PixelSize(bitmap.width, bitmap.height).isSmallerThan(original)
		val gainmap = bitmap.hasGainmapCompat()
		val wideGamut = bitmap.colorSpace.isWideGamutForOutput()
		if (!gainmap && !wideGamut) {
			return Preview.Still(bitmap, original, tiles, heifOrientation, PageOutput.ORDINARY, tileTurn = null)
		}
		val tileTurn = if (tiles) OutputModeRule.tileTurn(heifOrientation, exifOrientation) else null
		val output = OutputModeRule.decide(Build.VERSION.SDK_INT, gainmap, wideGamut, tileTurn)
		return Preview.Still(bitmap, original, tiles, heifOrientation, output, tileTurn)
	}

	/**
	 * BitmapFactory never applies an orientation, so the second path applies it for every format, by the orientation
	 * of the helper ZoomImage turns its tiles with ([turnBitmap]). HEIF turns by the container rotation alone
	 * ([Orientation.heif]), as on the first path; if that cannot be read it is drawn as stored and gets no tiles.
	 */
	private fun readOrientation(input: ImageInput, mimeType: String?): Orientation {
		if (!PreviewGeometry.isHeif(mimeType)) {
			return Orientation(ExifOrientationHelper(readExifOrientation(input::openStream)), null)
		}
		val heif = readHeifOrientationOrNull(input)
		return Orientation(ExifOrientationHelper(heif ?: ExifInterface.ORIENTATION_NORMAL), heif)
	}

	private class Orientation(val helper: ExifOrientationHelper, val heif: Int?)

	/** What `BitmapFactory` reads of the header: [mimeType] and the size as stored, before any orientation. */
	private class Bounds(val mimeType: String?, val stored: PixelSize)

	private fun readHeifOrientationOrNull(input: ImageInput): Int? = try {
		readHeifOrientation(input::openDescriptor)
	} catch (e: Throwable) {
		null
	}

	private fun IntSizeCompat.toPixelSize() = PixelSize(width, height)

	/** Ends the first path without a result, so that [decode] goes on with the second one. */
	private class LeftToSecondPath : Exception()

	/** Ends the still decode of an animated image of [size], so that it is decoded as an animation. */
	private class Animated(val size: PixelSize) : Exception()

	private companion object {

		/** Enough for the segment headers [EncodedHeader] reads; what it skips is skipped on the file. */
		const val HEADER_READ_BUFFER = 512
	}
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
 * [bitmap] turned as [helper] turns it, the same matrix (mirror, then rotation, then moved back into view), but with
 * the platform's matrix-based `Bitmap.createBitmap`, which keeps the colour space of [bitmap] and, from API 34,
 * transforms its gain map with the same matrix and attaches it (AOSP `Bitmap.java`, `createBitmap` and
 * `transformGainmap`). ZoomImage's own `applyToBitmap` draws into a new sRGB bitmap and loses both. Quarter turns and
 * mirrors move whole pixels, so the result is the same picture as the helper's. Returns [bitmap] itself when the
 * orientation needs no turn; otherwise a new bitmap, and [bitmap] stays the caller's to free.
 *
 * The matrix order is a copy of ZoomImage 1.7.0's own turn (`ExifOrientationHelper.applyToBitmap`) and has to be
 * checked again on every ZoomImage upgrade.
 */
internal fun turnBitmap(helper: ExifOrientationHelper, bitmap: Bitmap): Bitmap {
	val rotated = helper.rotationDegrees % 360 != 0
	if (!helper.isFlipped && !rotated) {
		return bitmap
	}
	val matrix = Matrix().apply {
		if (helper.isFlipped) {
			postScale(-1f, 1f)
		}
		if (rotated) {
			postRotate(helper.rotationDegrees.toFloat())
		}
	}
	return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

/** Whether [this] carries a gain map; gain maps exist from API 34. */
internal fun Bitmap.hasGainmapCompat(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && hasGainmap()

/**
 * Whether a bitmap in this colour space holds colours outside sRGB that a wide colour window shows and a default one
 * clips. The extended-range sRGB spaces of an RGBA_F16 decode are not counted: the encoded image was sRGB, so it holds
 * no colours outside sRGB, and a wide colour window would only cost memory and GPU work.
 */
internal fun ColorSpace?.isWideGamutForOutput(): Boolean {
	if (this == null || !isWideGamut) {
		return false
	}
	return this != ColorSpace.get(ColorSpace.Named.EXTENDED_SRGB) && this != ColorSpace.get(ColorSpace.Named.LINEAR_EXTENDED_SRGB)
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
