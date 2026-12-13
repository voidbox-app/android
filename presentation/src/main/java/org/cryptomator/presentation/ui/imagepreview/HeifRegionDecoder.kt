package org.cryptomator.presentation.ui.imagepreview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import com.github.panpf.zoomimage.subsampling.ImageInfo
import com.github.panpf.zoomimage.subsampling.ImageSource
import com.github.panpf.zoomimage.subsampling.RegionDecoder
import com.github.panpf.zoomimage.subsampling.SubsamplingImage
import com.github.panpf.zoomimage.subsampling.internal.ExifOrientationHelper
import com.github.panpf.zoomimage.subsampling.internal.applyToImageInfo
import com.github.panpf.zoomimage.util.IntRectCompat
import com.github.panpf.zoomimage.util.IntSizeCompat
import com.github.panpf.zoomimage.util.isAvifFile
import com.github.panpf.zoomimage.util.isHeifFile
import okio.buffer
import java.io.FileDescriptor
import java.io.IOException
import java.io.InputStream

/**
 * Which HEIF-family images [HeifRegionDecoder] takes instead of ZoomImage's own decoder.
 *
 * ZoomImage reads the orientation of a HEIF or AVIF file through a stream whose `available()` counts only buffered
 * bytes; `ExifInterface` then cannot reach the container rotation of a file whose metadata is larger than that
 * buffer and reports "undefined". JPEG, PNG and WebP are read front to back and are not affected.
 */
internal object HeifTiles {

	/** The retriever's image rotation exists from Android 9; on Android 8.1 ZoomImage's own decoder stays in charge. */
	const val MIN_SDK_HEIF = 28

	/** `BitmapRegionDecoder` takes AVIF from API 37, the same rule ZoomImage's own decoder uses. */
	const val MIN_SDK_AVIF = 37

	/** AVIF is taken only to keep it from ZoomImage's own decoder: it gets no tiles (see [drawsTiles]). */
	fun accepts(header: ByteArray, sdk: Int): Boolean = when {
		isHeifFile(header) -> sdk >= MIN_SDK_HEIF
		isAvifFile(header) -> sdk >= MIN_SDK_AVIF
		else -> false
	}

	/**
	 * HEIF only. The platform AVIF preview turns by the container rotation and mirrors by the container mirror
	 * (`imir`); no platform read reports that mirror, so tiles could not be made to agree with every AVIF preview.
	 */
	fun drawsTiles(header: ByteArray): Boolean = isHeifFile(header)

	fun isHeifMimeType(mimeType: String?): Boolean = mimeType == "image/heic" || mimeType == "image/heif"

	fun supportsMimeType(mimeType: String, sdk: Int): Boolean = isHeifMimeType(mimeType) && sdk >= MIN_SDK_HEIF

	/**
	 * The EXIF orientation for the retriever's image rotation (clockwise degrees; the platform turns the HEIF
	 * `irot` angle, counter-clockwise, into these), or null when it is absent or not one of the four. The same
	 * mapping as the platform HEIF preview (`SkHeifCodec`: 90 -> right-top = 6, 180 -> 3, 270 -> 8).
	 */
	fun orientationForRotation(rotation: String?): Int? = when (rotation?.trim()) {
		"0" -> ExifInterface.ORIENTATION_NORMAL
		"90" -> ExifInterface.ORIENTATION_ROTATE_90
		"180" -> ExifInterface.ORIENTATION_ROTATE_180
		"270" -> ExifInterface.ORIENTATION_ROTATE_270
		else -> null
	}
}

/**
 * The orientation of a HEIF file from its container rotation alone: the value the platform HEIF preview turns by.
 * The EXIF tag is not read; the preview ignores it. Throws when the rotation cannot be read or is absent.
 */
internal fun readHeifOrientation(open: () -> ParcelFileDescriptor): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
	HeifTiles.orientationForRotation(readContainerRotation(open)) ?: throw IOException()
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
internal class DescriptorDataSource(private val descriptor: FileDescriptor, private val size: Long) : MediaDataSource() {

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

/**
 * Tiles of a HEIF vault image. The same as ZoomImage's own `AndroidRegionDecoder` (same stream into the platform
 * `BitmapRegionDecoder`, `inSampleSize` only, no bitmap pool, ZoomImage's own orientation helper for regions and
 * bitmaps) except for where the orientation comes from: the container rotation alone ([readHeifOrientation]), the
 * value the preview turns by. A rotation that cannot be read means no tiles. Everything it opens is closed on every
 * path: on a failed prepare or decode here, and through [OpenDecoders] for a decoder ZoomImage drops while building
 * it.
 */
internal class HeifRegionDecoder(
	private val source: VaultImageSource,
	imageInfo: ImageInfo? = null,
	orientation: Int? = null,
	private val readOrientation: (VaultImageSource) -> Int = { readHeifOrientation(it::openDescriptor) },
) : RegionDecoder {

	private val infoLock = Any()
	private var imageInfo: ImageInfo? = imageInfo
	private var orientation: Int? = orientation

	private val prepareLock = Any()
	private val stateLock = Any()
	private var closed = false
	private var stream: InputStream? = null
	private var regionDecoder: BitmapRegionDecoder? = null

	/** The orientation tiles are turned by, once [getImageInfo] has read it (or a copy was made after that). */
	val tileOrientation: Int?
		get() = synchronized(infoLock) { orientation }

	override fun getImageInfo(): ImageInfo {
		synchronized(infoLock) {
			imageInfo?.let { return it }
			val orientation = readOrientation(source)
			val oriented = ExifOrientationHelper(orientation).applyToImageInfo(readStoredInfo())
			this.orientation = orientation
			this.imageInfo = oriented
			return oriented
		}
	}

	private fun readStoredInfo(): ImageInfo {
		val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		source.openSource().buffer().inputStream().use { BitmapFactory.decodeStream(it, null, options) }
		if (options.outWidth <= 0 || options.outHeight <= 0) {
			throw IOException()
		}
		return ImageInfo(IntSizeCompat(options.outWidth, options.outHeight), options.outMimeType.orEmpty())
	}

	override fun prepare() {
		synchronized(prepareLock) {
			prepareLocked()
		}
	}

	private fun prepareLocked() {
		synchronized(stateLock) {
			if (closed) {
				throw IOException()
			}
			if (regionDecoder != null) {
				return
			}
		}
		if (!source.openDecoders.add(this)) {
			close()
			throw IOException()
		}
		try {
			val stream = source.openSource().buffer().inputStream().buffered()
			synchronized(stateLock) {
				if (closed) {
					stream.closeSilently()
					throw IOException()
				}
				// set before the platform decoder reads it, so that close() from another thread ends the read
				this.stream = stream
			}
			val decoder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				BitmapRegionDecoder.newInstance(stream)
			} else {
				@Suppress("DEPRECATION")
				BitmapRegionDecoder.newInstance(stream, false)
			} ?: throw IOException()
			synchronized(stateLock) {
				if (closed) {
					decoder.recycle()
					throw IOException()
				}
				regionDecoder = decoder
			}
		} catch (e: Throwable) {
			close()
			throw e
		}
	}

	/** A decoder whose decode failed is not reused by ZoomImage, so it closes itself before passing the failure on. */
	override fun decodeRegion(region: IntRectCompat, sampleSize: Int): Bitmap = try {
		prepare()
		val imageInfo = getImageInfo()
		val helper = ExifOrientationHelper(checkNotNull(tileOrientation))
		val stored = helper.applyToRect(region, imageInfo.size, reverse = true)
		val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
		val decoder = checkNotNull(synchronized(stateLock) { regionDecoder })
		val bitmap = decoder.decodeRegion(Rect(stored.left, stored.top, stored.right, stored.bottom), options) ?: throw IOException()
		helper.applyToBitmap(bitmap)
	} catch (e: Throwable) {
		close()
		throw e
	}

	override fun close() {
		val (decoder, stream) = synchronized(stateLock) {
			if (closed) {
				return
			}
			closed = true
			val open = regionDecoder to stream
			regionDecoder = null
			this.stream = null
			open
		}
		decoder?.recycle()
		stream?.closeSilently()
		source.openDecoders.remove(this)
	}

	override fun copy(): RegionDecoder = synchronized(infoLock) {
		HeifRegionDecoder(source, imageInfo, orientation, readOrientation)
	}

	override fun equals(other: Any?): Boolean = other is HeifRegionDecoder && other.source == source

	override fun hashCode(): Int = source.hashCode()

	override fun toString(): String = "HeifRegionDecoder($source)"

	/** Asked before ZoomImage's own factories; takes only HEIF-family vault images and draws tiles for HEIF (see [HeifTiles]). */
	class Factory : RegionDecoder.Factory {

		override suspend fun accept(subsamplingImage: SubsamplingImage): Boolean {
			val wrapper = subsamplingImage.imageSource as? ImageSource.WrapperFactory ?: return false
			return wrapper.imageSource is VaultImageSource && HeifTiles.accepts(subsamplingImage.headerBytes(), Build.VERSION.SDK_INT)
		}

		override fun checkSupport(mimeType: String): Boolean = HeifTiles.supportsMimeType(mimeType, Build.VERSION.SDK_INT)

		/** Throws for AVIF before anything is opened: ZoomImage then shows no tiles for it. */
		override suspend fun create(subsamplingImage: SubsamplingImage, imageSource: ImageSource): RegionDecoder {
			val source = imageSource as? VaultImageSource ?: throw IOException()
			if (!HeifTiles.drawsTiles(subsamplingImage.headerBytes())) {
				throw IOException()
			}
			return HeifRegionDecoder(source)
		}

		override fun equals(other: Any?): Boolean = other is Factory

		override fun hashCode(): Int = Factory::class.hashCode()

		override fun toString(): String = "HeifRegionDecoder"
	}
}
