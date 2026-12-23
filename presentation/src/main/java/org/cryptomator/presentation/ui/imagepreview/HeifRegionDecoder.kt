package org.cryptomator.presentation.ui.imagepreview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Build
import com.github.panpf.zoomimage.subsampling.ImageInfo
import com.github.panpf.zoomimage.subsampling.ImageSource
import com.github.panpf.zoomimage.subsampling.RegionDecoder
import com.github.panpf.zoomimage.subsampling.SubsamplingImage
import com.github.panpf.zoomimage.subsampling.internal.ExifOrientationHelper
import com.github.panpf.zoomimage.util.IntRectCompat
import com.github.panpf.zoomimage.util.IntSizeCompat
import okio.buffer
import java.io.IOException
import java.io.InputStream

/**
 * Workaround: tiles of a HEIF vault image, in place of ZoomImage's own `AndroidRegionDecoder`.
 *
 * The defect it works around (panpf/zoomimage#129): ZoomImage 1.7.0 reads a tile orientation with androidx
 * `ExifInterface` from `openSource().buffer().inputStream()`. For HEIF, `ExifInterface` hands the platform metadata
 * retriever a data source that never reads past `available()`, and okio's `available()` counts only the bytes already
 * buffered (one 8 KiB segment). A HEIF whose metadata is larger than that gets "undefined": a turned photo then gets no
 * tiles, or tiles upside down. Besides, from API 29 `ExifInterface` lets the EXIF tag override the container
 * rotation, while the platform HEIF decoder that draws the preview turns by the container rotation alone.
 *
 * This decoder is ZoomImage's own sequence (the same stream into the platform `BitmapRegionDecoder`, `inSampleSize`
 * only, no bitmap pool, ZoomImage's orientation helper for regions) with two differences: it turns by the container
 * rotation the preview decode has read ([VaultImageSource.heifOrientation]), without which there are no tiles; and it
 * turns a tile with the platform's matrix-based bitmap creation ([turnBitmap]), which keeps the tile's gain map and
 * colour space as the preview keeps them, where the helper's own turn loses both.
 *
 * It can be removed, together with its factory registration in [VaultImageView], once ZoomImage's own decoder turns
 * HEIF tiles by the container rotation read from the whole file, or takes the orientation from the app, and keeps a
 * tile's gain map and colour space through the turn; `OutputModeRule.tileTurn` then changes with it.
 */
internal class HeifRegionDecoder(private val source: VaultImageSource, imageInfo: ImageInfo? = null) : RegionDecoder {

	private var imageInfo: ImageInfo? = imageInfo
	private var stream: InputStream? = null
	private var regionDecoder: BitmapRegionDecoder? = null

	override fun getImageInfo(): ImageInfo = synchronized(this) {
		imageInfo ?: run {
			val orientation = source.heifOrientation ?: throw IOException()
			val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
			source.openSource().buffer().inputStream().use { BitmapFactory.decodeStream(it, null, options) }
			if (options.outWidth <= 0 || options.outHeight <= 0) {
				throw IOException()
			}
			val stored = IntSizeCompat(options.outWidth, options.outHeight)
			ImageInfo(ExifOrientationHelper(orientation).applyToSize(stored), options.outMimeType.orEmpty()).also { imageInfo = it }
		}
	}

	override fun prepare() {
		if (regionDecoder != null) {
			return
		}
		val stream = source.openSource().buffer().inputStream().buffered()
		val decoder = try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				BitmapRegionDecoder.newInstance(stream)
			} else {
				@Suppress("DEPRECATION")
				BitmapRegionDecoder.newInstance(stream, false)
			} ?: throw IOException()
		} catch (e: Throwable) {
			stream.closeSilently()
			throw e
		}
		this.stream = stream
		this.regionDecoder = decoder
	}

	/** A decoder whose decode failed is not reused by ZoomImage and not closed by it, so it closes itself. */
	override fun decodeRegion(region: IntRectCompat, sampleSize: Int): Bitmap = try {
		prepare()
		val imageInfo = getImageInfo()
		val helper = ExifOrientationHelper(checkNotNull(source.heifOrientation))
		val stored = helper.applyToRect(region, imageInfo.size, reverse = true)
		val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
		val bitmap = checkNotNull(regionDecoder).decodeRegion(Rect(stored.left, stored.top, stored.right, stored.bottom), options) ?: throw IOException()
		// the same turn as the helper's, keeping the tile's gain map and colour space, as the preview keeps them
		val turned = turnBitmap(helper, bitmap)
		// the turn draws into a new bitmap; the stored one is freed now rather than left to the garbage collector
		if (turned !== bitmap) {
			bitmap.recycle()
		}
		turned
	} catch (e: Throwable) {
		close()
		throw e
	}

	override fun close() {
		regionDecoder?.recycle()
		regionDecoder = null
		stream?.closeSilently()
		stream = null
	}

	override fun copy(): RegionDecoder = HeifRegionDecoder(source, synchronized(this) { imageInfo })

	override fun equals(other: Any?): Boolean = other is HeifRegionDecoder && other.source == source

	override fun hashCode(): Int = source.hashCode()

	override fun toString(): String = "HeifRegionDecoder($source)"

	/**
	 * Asked before ZoomImage's own factories. Takes every vault image that carries a container rotation, which is
	 * exactly the set of HEIF images the page decided to give tiles, so that ZoomImage's own decoder with its
	 * cut-short orientation read never draws one, whatever ZoomImage's header check says.
	 */
	class Factory : RegionDecoder.Factory {

		override suspend fun accept(subsamplingImage: SubsamplingImage): Boolean {
			val wrapper = subsamplingImage.imageSource as? ImageSource.WrapperFactory ?: return false
			return (wrapper.imageSource as? VaultImageSource)?.heifOrientation != null
		}

		override fun checkSupport(mimeType: String): Boolean = PreviewGeometry.isHeif(mimeType)

		override suspend fun create(subsamplingImage: SubsamplingImage, imageSource: ImageSource): RegionDecoder {
			return HeifRegionDecoder(imageSource as? VaultImageSource ?: throw IOException())
		}

		override fun equals(other: Any?): Boolean = other is Factory

		override fun hashCode(): Int = Factory::class.hashCode()

		override fun toString(): String = "HeifRegionDecoder"
	}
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
