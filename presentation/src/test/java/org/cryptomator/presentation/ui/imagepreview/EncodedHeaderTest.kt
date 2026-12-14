package org.cryptomator.presentation.ui.imagepreview

import org.cryptomator.presentation.ui.imagepreview.DecodeLayout.COEFFICIENTS
import org.cryptomator.presentation.ui.imagepreview.DecodeLayout.DEEP_FULL_FRAME
import org.cryptomator.presentation.ui.imagepreview.DecodeLayout.FULL_FRAME
import org.cryptomator.presentation.ui.imagepreview.DecodeLayout.ROWS
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream

class EncodedHeaderTest {

	@Test
	fun `a baseline JPEG needs no full buffer`() {
		assertEquals(ROWS, jpeg(app0(), dqt(), frame(0xC0, 3), dht(), scan(3)))
	}

	@Test
	fun `a progressive JPEG needs the full buffer`() {
		assertEquals(COEFFICIENTS, jpeg(app0(), dqt(), frame(0xC2, 3), dht(), scan(3)))
	}

	@Test
	fun `a sequential JPEG whose first scan has fewer components than the frame needs the full buffer`() {
		assertEquals(COEFFICIENTS, jpeg(dqt(), frame(0xC0, 3), dht(), scan(1)))
	}

	@Test
	fun `a progressive thumbnail inside the EXIF block does not count, the main frame does`() {
		val thumbnail = soi() + frame(0xC2, 3) + scan(3) + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
		val exif = segment(0xE1, "Exif".toByteArray() + ByteArray(2) + thumbnail)
		assertEquals(ROWS, jpeg(exif, dqt(), frame(0xC0, 3), dht(), scan(3)))
		assertEquals(COEFFICIENTS, jpeg(exif, dqt(), frame(0xC2, 3), dht(), scan(3)))
	}

	@Test
	fun `a greyscale baseline JPEG needs no full buffer`() {
		assertEquals(ROWS, jpeg(frame(0xC0, 1), scan(1)))
	}

	@Test
	fun `fill bytes before a marker are passed over`() {
		val bytes = soi() + byteArrayOf(0xFF.toByte(), 0xFF.toByte()) + frame(0xC2, 3) + scan(3)
		assertEquals(COEFFICIENTS, EncodedHeader.jpegLayout(ByteArrayInputStream(bytes)))
	}

	@Test
	fun `a stream that never skips is read through instead`() {
		val bytes = soi() + app1(1000) + frame(0xC2, 3) + scan(3)
		val noSkip = object : InputStream() {
			val inner = ByteArrayInputStream(bytes)
			override fun read(): Int = inner.read()
			override fun skip(n: Long): Long = 0
		}
		assertEquals(COEFFICIENTS, EncodedHeader.jpegLayout(noSkip))
	}

	@Test
	fun `crafted or broken JPEG headers are not known`() {
		val cases = listOf(
			"not a JPEG" to PNG_START + ByteArray(40),
			"cut inside a segment" to (soi() + app1(1000)).copyOf(30),
			"length below 2" to soi() + byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, 1),
			"scan before frame" to soi() + scan(3),
			"end of image before the scan" to soi() + frame(0xC0, 3) + byteArrayOf(0xFF.toByte(), 0xD9.toByte()),
			"second frame" to soi() + frame(0xC0, 3) + frame(0xC2, 3) + scan(3),
			"scan with more components than the frame" to soi() + frame(0xC0, 1) + scan(3),
			"scan without components" to soi() + frame(0xC0, 3) + scan(0),
			"frame without components" to soi() + frame(0xC0, 0) + scan(1),
			"frame too short" to soi() + segment(0xC0, ByteArray(4)) + scan(1),
			"no marker byte" to soi() + byteArrayOf(0x12, 0x34),
			"empty" to ByteArray(0),
		)
		for ((case, bytes) in cases) {
			assertNull(EncodedHeader.jpegLayout(ByteArrayInputStream(bytes)), case)
		}
	}

	@Test
	fun `at most MAX_JPEG_SEGMENTS segments are read before the scan`() {
		val comments = { count: Int -> (1..count).fold(ByteArray(0)) { all, _ -> all + segment(0xFE, ByteArray(0)) } }
		val withinLimit = soi() + comments(EncodedHeader.MAX_JPEG_SEGMENTS - 2) + frame(0xC2, 3) + scan(3)
		val pastLimit = soi() + comments(EncodedHeader.MAX_JPEG_SEGMENTS - 1) + frame(0xC2, 3) + scan(3)
		assertEquals(COEFFICIENTS, EncodedHeader.jpegLayout(ByteArrayInputStream(withinLimit)))
		assertNull(EncodedHeader.jpegLayout(ByteArrayInputStream(pastLimit)))
	}

	@Test
	fun `a header that goes on past MAX_JPEG_OFFSET is not known and not read past it`() {
		val stream = EndlessSegments()
		assertNull(EncodedHeader.jpegLayout(stream))
		assertTrue(stream.consumed <= EncodedHeader.MAX_JPEG_OFFSET, "consumed ${stream.consumed}")
	}

	@Test
	fun `interlace, bit depth and colour type of a PNG are read from its IHDR chunk`() {
		assertEquals(ROWS, EncodedHeader.pngLayout(ByteArrayInputStream(png(interlace = 0))))
		assertEquals(FULL_FRAME, EncodedHeader.pngLayout(ByteArrayInputStream(png(interlace = 1))))
		assertEquals(DEEP_FULL_FRAME, EncodedHeader.pngLayout(ByteArrayInputStream(png(interlace = 1, bitDepth = 16, colourType = 6))))
		assertEquals(DEEP_FULL_FRAME, EncodedHeader.pngLayout(ByteArrayInputStream(png(interlace = 1, bitDepth = 16, colourType = 2))))
		assertEquals(FULL_FRAME, EncodedHeader.pngLayout(ByteArrayInputStream(png(interlace = 1, bitDepth = 16, colourType = 4))))
		assertEquals(ROWS, EncodedHeader.pngLayout(ByteArrayInputStream(png(interlace = 0, bitDepth = 16, colourType = 6))))
	}

	@Test
	fun `lossless WebP data needs a full frame, lossy data does not`() {
		assertEquals(FULL_FRAME, webp(chunk("VP8L", 20)))
		assertEquals(ROWS, webp(chunk("VP8 ", 20)))
		assertEquals(FULL_FRAME, webp(chunk("VP8X", 10), chunk("ICCP", 101), chunk("VP8L", 20)))
		assertEquals(FULL_FRAME, webp(chunk("VP8X", 10), chunk("ALPH", 9, firstByte = 1), chunk("VP8 ", 20)))
		assertEquals(ROWS, webp(chunk("VP8X", 10), chunk("ALPH", 9, firstByte = 0), chunk("VP8 ", 20)))
		assertEquals(FULL_FRAME, webp(chunk("VP8X", 10), chunk("ANIM", 6), anmf(chunk("VP8L", 20))))
		assertEquals(ROWS, webp(chunk("VP8X", 10), chunk("ANIM", 6), anmf(chunk("VP8 ", 20))))
	}

	@Test
	fun `crafted or broken WebP headers are not known`() {
		val cases = listOf(
			"not RIFF" to soi() + ByteArray(40),
			"not WEBP" to riff("WAVE".toByteArray() + chunk("VP8L", 20)),
			"no image chunk" to riff("WEBP".toByteArray() + chunk("VP8X", 10) + chunk("EXIF", 30)),
			"cut inside a chunk" to riff("WEBP".toByteArray() + chunk("VP8X", 10) + chunk("ICCP", 101)).copyOf(40),
			"frame shorter than its header" to riff("WEBP".toByteArray() + chunk("ANMF", 8)),
			"chunk size past the end" to riff("WEBP".toByteArray() + chunkHeader("ICCP", 0xFFFFFFF0L)),
		)
		for ((case, bytes) in cases) {
			assertNull(EncodedHeader.webpLayout(ByteArrayInputStream(bytes)), case)
		}
	}

	@Test
	fun `at most MAX_WEBP_CHUNKS chunks are read before the image data`() {
		val metadata = { count: Int -> (1..count).fold(ByteArray(0)) { all, _ -> all + chunk("EXIF", 2) } }
		assertEquals(FULL_FRAME, webp(metadata(EncodedHeader.MAX_WEBP_CHUNKS - 1), chunk("VP8L", 20)))
		assertNull(webp(metadata(EncodedHeader.MAX_WEBP_CHUNKS), chunk("VP8L", 20)))
	}

	@Test
	fun `crafted or broken PNG headers are not known`() {
		val cases = listOf(
			"unknown interlace method" to png(interlace = 2),
			"not a PNG" to soi() + ByteArray(40),
			"first chunk not IHDR" to png(interlace = 0).also { it[12] = 'g'.code.toByte() },
			"IHDR length not 13" to png(interlace = 0).also { it[11] = 14 },
			"cut before the interlace byte" to png(interlace = 1).copyOf(28),
		)
		for ((case, bytes) in cases) {
			assertNull(EncodedHeader.pngLayout(ByteArrayInputStream(bytes)), case)
		}
	}

	@Test
	fun `a PNG is not read past its IHDR chunk`() {
		val stream = ByteArrayInputStream(png(interlace = 1) + ByteArray(100))
		EncodedHeader.pngLayout(stream)
		assertEquals(100, stream.available())
	}

	private fun jpeg(vararg segments: ByteArray): DecodeLayout? = EncodedHeader.jpegLayout(ByteArrayInputStream(segments.fold(soi()) { all, next -> all + next }))

	private fun soi() = byteArrayOf(0xFF.toByte(), 0xD8.toByte())

	private fun segment(marker: Int, payload: ByteArray): ByteArray {
		val length = payload.size + 2
		return byteArrayOf(0xFF.toByte(), marker.toByte(), (length shr 8).toByte(), length.toByte()) + payload
	}

	private fun app0() = segment(0xE0, "JFIF".toByteArray() + ByteArray(10))

	private fun app1(size: Int) = segment(0xE1, "Exif".toByteArray() + ByteArray(size))

	private fun dqt() = segment(0xDB, ByteArray(65))

	private fun dht() = segment(0xC4, ByteArray(30))

	/** Precision 8, 6000 x 4000, then [components] components of three bytes each. */
	private fun frame(marker: Int, components: Int): ByteArray {
		val payload = ByteArrayOutputStream()
		payload.write(byteArrayOf(8, 0x0F, 0xA0.toByte(), 0x17, 0x70, components.toByte()))
		repeat(components) { payload.write(byteArrayOf((it + 1).toByte(), 0x11, 0)) }
		return segment(marker, payload.toByteArray())
	}

	private fun scan(components: Int): ByteArray {
		val payload = ByteArrayOutputStream()
		payload.write(components)
		repeat(components) { payload.write(byteArrayOf((it + 1).toByte(), 0)) }
		payload.write(byteArrayOf(0, 63, 0))
		return segment(0xDA, payload.toByteArray())
	}

	/** Signature, IHDR of 4000 x 3000 with [bitDepth] and [colourType] (8-bit RGBA by default), then [interlace]. */
	private fun png(interlace: Int, bitDepth: Int = 8, colourType: Int = 6): ByteArray =
		PNG_START + byteArrayOf(0, 0, 0x0F, 0xA0.toByte(), 0, 0, 0x0B, 0xB8.toByte(), bitDepth.toByte(), colourType.toByte(), 0, 0, interlace.toByte())

	private fun webp(vararg chunks: ByteArray): DecodeLayout? = EncodedHeader.webpLayout(ByteArrayInputStream(riff(chunks.fold("WEBP".toByteArray()) { all, next -> all + next })))

	private fun riff(body: ByteArray): ByteArray = "RIFF".toByteArray() + littleEndian(body.size.toLong()) + body

	private fun chunkHeader(fourCc: String, size: Long): ByteArray = fourCc.toByteArray() + littleEndian(size)

	/** A chunk of [size] bytes, padded to an even length, starting with [firstByte]. */
	private fun chunk(fourCc: String, size: Int, firstByte: Int = 0): ByteArray {
		val payload = ByteArray(size + (size and 1))
		payload[0] = firstByte.toByte()
		return chunkHeader(fourCc, size.toLong()) + payload
	}

	/** An animation frame: its 16-byte header, then [frameChunks]. */
	private fun anmf(frameChunks: ByteArray): ByteArray = chunkHeader("ANMF", 16L + frameChunks.size) + ByteArray(16) + frameChunks

	private fun littleEndian(value: Long): ByteArray = ByteArray(4) { (value shr (8 * it)).toByte() }

	/** A JPEG start followed by APP1 segments of the largest length without end, produced as it is read or skipped. */
	private class EndlessSegments : InputStream() {

		var consumed = 0L

		override fun read(): Int {
			val value = byteAt(consumed)
			consumed++
			return value
		}

		override fun skip(n: Long): Long {
			consumed += n
			return n
		}

		/** SOI, then segments of 2 + 65535 bytes: FF E1 FF FF and 65533 zeros. */
		private fun byteAt(position: Long): Int {
			if (position < 2) {
				return if (position == 0L) 0xFF else 0xD8
			}
			return when ((position - 2) % (2 + 0xFFFF)) {
				0L -> 0xFF
				1L -> 0xE1
				2L, 3L -> 0xFF
				else -> 0
			}
		}
	}

	private companion object {

		val PNG_START = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52)
	}
}
