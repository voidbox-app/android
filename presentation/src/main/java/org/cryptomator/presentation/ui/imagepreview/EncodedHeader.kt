package org.cryptomator.presentation.ui.imagepreview

import java.io.InputStream

/**
 * Workaround: the header facts [HeavyImageRule] needs and no API on the classpath reports. `BitmapFactory`,
 * `ImageDecoder` and `ExifInterface` give the type and the size of an image, but not whether a JPEG is progressive or
 * multi-scan, whether a PNG is interlaced and at which bit depth, nor whether a WebP is lossless. So the start of the
 * file is read here, and nothing else: segment and chunk headers, never pixel data. Every read is bounds-checked;
 * anything unexpected, and a file that does not reach the answer within the bounds, gives null ("not known"), and the
 * image is then decoded as before this rule. Each function gives the [DecodeLayout] its fact means.
 */
internal object EncodedHeader {

	/** Reads the header of [format] from [stream]. */
	fun layout(format: ScannedFormat, stream: InputStream): DecodeLayout? = when (format) {
		ScannedFormat.JPEG -> jpegLayout(stream)
		ScannedFormat.PNG -> pngLayout(stream)
		ScannedFormat.WEBP -> webpLayout(stream)
	}

	/** A JPEG's first scan is expected within this many bytes from its start; segments beyond are skipped, not read. */
	const val MAX_JPEG_OFFSET = 16L * 1024 * 1024

	/** At most this many segments before the first scan (extended XMP and ICC profiles come in segments of 64 KiB). */
	const val MAX_JPEG_SEGMENTS = 1024

	/** A WebP's chunks are expected within this many bytes; chunks beyond are skipped, not read. */
	const val MAX_WEBP_OFFSET = 16L * 1024 * 1024

	/** At most this many chunks before the image data. */
	const val MAX_WEBP_CHUNKS = 64

	/**
	 * [DecodeLayout.COEFFICIENTS] when libjpeg-turbo needs its full-image coefficient buffer for this JPEG: a
	 * progressive frame (SOF2, SOF6, SOF10, SOF14) or a first scan with fewer components than the frame (multi-scan
	 * sequential), the two conditions of `jdinput.c` `initial_setup`; else [DecodeLayout.ROWS]. Reads segment headers
	 * up to the first SOS marker.
	 */
	fun jpegLayout(stream: InputStream): DecodeLayout? {
		val reader = BoundedReader(stream, MAX_JPEG_OFFSET)
		if (reader.byte() != 0xFF || reader.byte() != MARKER_SOI) {
			return null
		}
		var frameComponents = 0
		var progressive = false
		repeat(MAX_JPEG_SEGMENTS) {
			if (reader.byte() != 0xFF) {
				return null
			}
			var marker = reader.byte()
			// any number of 0xFF fill bytes may precede a marker
			while (marker == 0xFF) {
				marker = reader.byte()
			}
			when {
				marker < 0 -> return null
				// markers without a length
				marker == MARKER_TEM || marker in MARKER_RST0..MARKER_RST7 -> return@repeat
				marker == MARKER_SOI || marker == MARKER_EOI -> return null
			}
			val length = reader.short()
			if (length < 2) {
				return null
			}
			when (marker) {
				in FRAME_MARKERS -> {
					// precision (1), height (2), width (2), component count (1)
					if (frameComponents != 0 || length < 8 || !reader.skip(5)) {
						return null
					}
					frameComponents = reader.byte()
					if (frameComponents <= 0 || !reader.skip(length - 8L)) {
						return null
					}
					progressive = marker in PROGRESSIVE_FRAME_MARKERS
				}
				MARKER_SOS -> {
					val scanComponents = reader.byte()
					if (frameComponents == 0 || scanComponents !in 1..frameComponents) {
						return null
					}
					return if (progressive || scanComponents < frameComponents) DecodeLayout.COEFFICIENTS else DecodeLayout.ROWS
				}
				else -> if (!reader.skip(length - 2L)) {
					return null
				}
			}
		}
		return null
	}

	/**
	 * From the IHDR chunk, which must be the first chunk: a non-interlaced PNG is [DecodeLayout.ROWS]. An interlaced
	 * (Adam7) one is decoded through a buffer of the whole image, [DecodeLayout.DEEP_FULL_FRAME] for 16-bit RGB or RGBA
	 * (Skia strips 16 bits only for grey, `SkPngCodec` `infoCallback`), else [DecodeLayout.FULL_FRAME].
	 */
	fun pngLayout(stream: InputStream): DecodeLayout? {
		val reader = BoundedReader(stream, PNG_IHDR_END)
		for (expected in PNG_SIGNATURE_AND_IHDR) {
			if (reader.byte() != expected) {
				return null
			}
		}
		// width (4), height (4), then bit depth, colour type, compression, filter, interlace
		if (!reader.skip(8)) {
			return null
		}
		val bitDepth = reader.byte()
		val colourType = reader.byte()
		if (!reader.skip(2)) {
			return null
		}
		return when (reader.byte()) {
			0 -> DecodeLayout.ROWS
			1 -> if (bitDepth == 16 && (colourType == PNG_RGB || colourType == PNG_RGBA)) DecodeLayout.DEEP_FULL_FRAME else DecodeLayout.FULL_FRAME
			else -> null
		}
	}

	/**
	 * [DecodeLayout.FULL_FRAME] for lossless image data: libwebp decodes a VP8L bitstream into a buffer of the whole
	 * image at 4 bytes per pixel, whatever the output size (`vp8l_dec.c` `AllocateInternalBuffers32b`), also for
	 * losslessly compressed alpha (ALPH, compression 1) of a lossy image; [DecodeLayout.ROWS] for lossy data. Walks
	 * the RIFF chunks (in the extended VP8X format, into the first animation frame) up to the first image data.
	 */
	fun webpLayout(stream: InputStream): DecodeLayout? {
		val reader = BoundedReader(stream, MAX_WEBP_OFFSET)
		if (reader.fourCc() != RIFF || !reader.skip(4) || reader.fourCc() != WEBP) {
			return null
		}
		repeat(MAX_WEBP_CHUNKS) {
			val chunk = reader.fourCc() ?: return null
			val size = reader.int32LittleEndian()
			if (size < 0) {
				return null
			}
			when (chunk) {
				VP8L -> return DecodeLayout.FULL_FRAME
				VP8 -> return DecodeLayout.ROWS
				ALPH -> {
					val header = reader.byte()
					if (header < 0 || size < 1) {
						return null
					}
					if ((header and 0x03) == 1) {
						return DecodeLayout.FULL_FRAME
					}
					if (!reader.skip(size - 1 + (size and 1L))) {
						return null
					}
				}
				// the frame's own header, then its chunks
				ANMF -> if (size < 16 || !reader.skip(16)) {
					return null
				}
				else -> if (!reader.skip(size + (size and 1L))) {
					return null
				}
			}
		}
		return null
	}

	private const val MARKER_SOI = 0xD8
	private const val MARKER_EOI = 0xD9
	private const val MARKER_SOS = 0xDA
	private const val MARKER_TEM = 0x01
	private const val MARKER_RST0 = 0xD0
	private const val MARKER_RST7 = 0xD7

	/** SOF0-SOF15 without DHT (C4), JPG (C8) and DAC (CC), which share the range. */
	private val FRAME_MARKERS = setOf(0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF)
	private val PROGRESSIVE_FRAME_MARKERS = setOf(0xC2, 0xC6, 0xCA, 0xCE)

	/** The PNG signature, then the first chunk's length (13) and type ("IHDR"). */
	private val PNG_SIGNATURE_AND_IHDR = intArrayOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52)

	/** Signature (8), chunk length and type (8), IHDR data (13). */
	private const val PNG_IHDR_END = 29L
	private const val PNG_RGB = 2
	private const val PNG_RGBA = 6

	private const val RIFF = "RIFF"
	private const val WEBP = "WEBP"
	private const val VP8 = "VP8 "
	private const val VP8L = "VP8L"
	private const val ALPH = "ALPH"
	private const val ANMF = "ANMF"

	/** Reads and skips through [stream], never past [limit] bytes from where it started. */
	private class BoundedReader(private val stream: InputStream, private val limit: Long) {

		private var offset = 0L

		/** The next byte, or -1 at the end of the stream or the limit. */
		fun byte(): Int {
			if (offset >= limit) {
				return -1
			}
			val value = stream.read()
			if (value >= 0) {
				offset++
			}
			return value
		}

		/** A big-endian 16-bit value, or -1. */
		fun short(): Int {
			val high = byte()
			val low = byte()
			return if (high < 0 || low < 0) -1 else (high shl 8) or low
		}

		/** Four bytes as ASCII, or null. */
		fun fourCc(): String? {
			val chars = CharArray(4)
			for (i in chars.indices) {
				val value = byte()
				if (value < 0) {
					return null
				}
				chars[i] = value.toChar()
			}
			return String(chars)
		}

		/** An unsigned little-endian 32-bit value, or -1. */
		fun int32LittleEndian(): Long {
			var value = 0L
			for (shift in 0 until 32 step 8) {
				val next = byte()
				if (next < 0) {
					return -1
				}
				value = value or (next.toLong() shl shift)
			}
			return value
		}

		/** Skips [count] bytes; false if the stream or the limit ends first. */
		fun skip(count: Long): Boolean {
			if (count < 0 || count > limit - offset) {
				return false
			}
			var remaining = count
			while (remaining > 0) {
				val skipped = stream.skip(remaining)
				if (skipped > 0) {
					remaining -= skipped
				} else if (stream.read() >= 0) {
					// skip() may move nothing without being at the end; a read tells which it is
					remaining--
				} else {
					return false
				}
			}
			offset += count
			return true
		}
	}
}
