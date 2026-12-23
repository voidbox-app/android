package org.cryptomator.presentation.viewer.image

import org.cryptomator.presentation.ui.imagepreview.PixelSize
import org.cryptomator.presentation.ui.imagepreview.PreviewGeometry

/** How the platform decoders hold an image while they decode it to the preview size. */
internal enum class DecodeLayout {

	/** Decoded a few rows at a time straight to the preview size: baseline JPEG, non-interlaced PNG, WebP, BMP. */
	ROWS,

	/**
	 * A progressive or multi-scan JPEG: libjpeg-turbo first keeps the DCT coefficients of the whole image, whatever
	 * the preview size (`jdmaster.c` `master_selection` asks `jinit_d_coef_controller` for a full buffer when the file
	 * has multiple scans, `jdinput.c` `initial_setup`).
	 */
	COEFFICIENTS,

	/**
	 * Decoded at full size and only then scaled: GIF (Wuffs cannot scale, so Skia decodes the whole canvas, AOSP
	 * `SkWuffsCodec.cpp` two-pass buffer, hwui `ImageDecoder.cpp` temporary bitmap), HEIF and AVIF (one full frame,
	 * from the platform's HEIF decoder `HeifDecoderImpl` or its AVIF decoder `SkCrabbyAvifCodec`), interlaced PNG
	 * (`SkPngCodec` interlace buffer of the whole image), lossless WebP (libwebp's VP8L buffer of the whole image).
	 */
	FULL_FRAME,

	/** A full frame at 16 bits per channel: a 16-bit RGB or RGBA interlaced PNG. */
	DEEP_FULL_FRAME,
}

/** The formats whose header [EncodedHeader] reads. */
internal enum class ScannedFormat { JPEG, PNG, WEBP }

/** What a page does with an image before decoding it. */
internal enum class HeavyOutcome {

	/** Decoded right away, as every image before this rule. */
	DECODE,

	/** Heavy, the device can handle it: a placeholder, decoded only when the person asks. */
	HEAVY,

	/** Too large for this device: a placeholder, decoded only when the person asks, at their own risk. */
	TOO_LARGE,
}

/** What the person can do on the placeholder of a heavy image. */
internal enum class HeavyAction {

	/** The whole picture as a reduced copy without tiles: [HeavyChoice.COMPRESSED]. */
	SHOW_COMPRESSED,

	/** The image as it is, with tiles where the image gets them: [HeavyChoice.ORIGINAL]. */
	SHOW_ORIGINAL,

	/** The viewer's share action. */
	OPEN_IN_ANOTHER_APP,
}

/** How a page decodes an image the person chose to see from its placeholder. */
internal enum class HeavyChoice { COMPRESSED, ORIGINAL }

/**
 * The device's memory as the rule judges it: [total] (`ActivityManager.MemoryInfo.totalMem`) sets both boundaries,
 * so the outcome for an image does not change with the memory that happens to be free.
 */
internal data class DeviceMemory(val total: Long)

/**
 * The one rule for images whose decode needs a very large amount of memory, from header information only, so that a
 * page decides before any pixel is decoded. Free of Android types so that it can be unit tested.
 */
internal object HeavyImageRule {

	/** A decode is heavy when it needs more than this share of the device's total memory: 1/16. */
	const val HEAVY_SHARE = 16L

	/** A decode is too large for the device when it needs more than this share of its total memory: 1/8. */
	const val TOO_LARGE_SHARE = 8L

	/**
	 * Bytes per pixel of the working memory: 6 for the coefficient buffer, the worst case libjpeg-turbo documents
	 * (`libjpeg.txt`, "Memory usage", 2 bytes per coefficient at 1x1 sampling); 4 for a full frame of 8-bit RGBA,
	 * which is also the bitmap the preview is decoded into; 8 for a full frame of 16-bit RGBA.
	 */
	private const val COEFFICIENT_BYTES = 6L
	private const val FRAME_BYTES = 4L
	private const val DEEP_FRAME_BYTES = 8L
	private const val SATURATED = Long.MAX_VALUE / 2

	/**
	 * The layout of a format, by its MIME type from the header. JPEG, PNG and WebP depend on header facts no platform
	 * API reports; [scan] reads them, only for the format at hand. A layout that is not known (null) counts as
	 * [DecodeLayout.ROWS], so such a file is decoded as before this rule.
	 */
	fun layoutOf(mimeType: String?, scan: (ScannedFormat) -> DecodeLayout?): DecodeLayout = when (mimeType?.lowercase()) {
		"image/jpeg" -> scan(ScannedFormat.JPEG) ?: DecodeLayout.ROWS
		"image/png" -> scan(ScannedFormat.PNG) ?: DecodeLayout.ROWS
		"image/webp" -> scan(ScannedFormat.WEBP) ?: DecodeLayout.ROWS
		"image/gif", "image/heic", "image/heif", "image/avif" -> DecodeLayout.FULL_FRAME
		else -> DecodeLayout.ROWS
	}

	/**
	 * The app's own estimate from the header: the need is the working memory of [layout] plus the preview bitmap (the
	 * size [size] takes in [box]). Heavy is a need above 1/[HEAVY_SHARE] of [DeviceMemory.total], too large for the
	 * device a need above 1/[TOO_LARGE_SHARE] of it. An invalid size is left to the decode, which reports it.
	 */
	fun decide(layout: DecodeLayout, size: PixelSize, box: PixelSize, memory: DeviceMemory): HeavyOutcome {
		if (size.width <= 0 || size.height <= 0) {
			return HeavyOutcome.DECODE
		}
		val needed = memoryNeeded(layout, size, box)
		return when {
			needed <= memory.total / HEAVY_SHARE -> HeavyOutcome.DECODE
			needed <= memory.total / TOO_LARGE_SHARE -> HeavyOutcome.HEAVY
			else -> HeavyOutcome.TOO_LARGE
		}
	}

	/**
	 * The main action and the second action of the placeholder. The main one is the reduced copy in both cases: once
	 * open it costs no more memory than the preview of an image without tiles. The second is the original, or another
	 * app when the image is [tooLarge].
	 */
	fun placeholderActions(tooLarge: Boolean): Pair<HeavyAction, HeavyAction> =
		HeavyAction.SHOW_COMPRESSED to if (tooLarge) HeavyAction.OPEN_IN_ANOTHER_APP else HeavyAction.SHOW_ORIGINAL

	private fun memoryNeeded(layout: DecodeLayout, size: PixelSize, box: PixelSize): Long {
		val preview = PreviewGeometry.fitInside(size, box)
		val previewBytes = preview.width.toLong() * preview.height * FRAME_BYTES
		val area = size.width.toLong() * size.height
		val working = when (layout) {
			DecodeLayout.ROWS -> 0L
			DecodeLayout.COEFFICIENTS -> saturatedTimes(area, COEFFICIENT_BYTES)
			DecodeLayout.FULL_FRAME -> saturatedTimes(area, FRAME_BYTES)
			DecodeLayout.DEEP_FULL_FRAME -> saturatedTimes(area, DEEP_FRAME_BYTES)
		}
		return working + previewBytes
	}

	/** A declared size can be up to Int.MAX_VALUE per side, so the product is capped well below Long.MAX_VALUE. */
	private fun saturatedTimes(area: Long, bytes: Long): Long = if (area > SATURATED / bytes) SATURATED else area * bytes
}
