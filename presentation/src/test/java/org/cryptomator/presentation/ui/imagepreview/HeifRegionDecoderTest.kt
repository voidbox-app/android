package org.cryptomator.presentation.ui.imagepreview

import com.github.panpf.zoomimage.subsampling.ImageInfo
import com.github.panpf.zoomimage.subsampling.internal.ExifOrientationHelper
import com.github.panpf.zoomimage.subsampling.internal.applyToImageInfo
import com.github.panpf.zoomimage.util.IntRectCompat
import com.github.panpf.zoomimage.util.IntSizeCompat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Executor

/**
 * The HEIF-family tile decoder: which images it takes, which orientations it draws tiles for, and the geometry of
 * the eight EXIF orientations as ZoomImage's helper (which the decoder uses) computes it, checked pixel by pixel
 * against the EXIF definitions written out here independently.
 */
class HeifRegionDecoderTest {

	// accept rule

	@ParameterizedTest
	@CsvSource(
		"heic, , 27, false", "heic, , 28, true", "heix, , 28, true", "mif1, heic, 27, false", "mif1, heic, 28, true",
		"mif1, heix, 37, true", "avif, , 36, false", "avif, , 37, true", "mif1, avif, 36, false", "mif1, avif, 37, true",
		"mp41, isom, 37, false", "'crx ', , 37, false",
	)
	fun `HEIF is taken from Android 9 and AVIF from API 37`(major: String, compatible: String?, sdk: Int, taken: Boolean) {
		assertEquals(taken, HeifTiles.accepts(ftyp(major, listOfNotNull(compatible)), sdk))
	}

	@Test
	fun `JPEG, PNG, WebP and an empty header stay with ZoomImage's own decoder`() {
		val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte()) + ByteArray(96)
		val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(92)
		val webp = "RIFF".toByteArray() + ByteArray(4) + "WEBPVP8 ".toByteArray() + ByteArray(88)

		listOf(jpeg, png, webp, ByteArray(0)).forEach { header ->
			assertFalse(HeifTiles.accepts(header, 37))
		}
	}

	@Test
	fun `tiles are drawn for HEIF, AVIF is taken only to get none`() {
		assertTrue(HeifTiles.drawsTiles(ftyp("heic", emptyList())))
		assertTrue(HeifTiles.drawsTiles(ftyp("mif1", listOf("heic"))))
		assertFalse(HeifTiles.drawsTiles(ftyp("avif", emptyList())))
		assertFalse(HeifTiles.drawsTiles(ftyp("mif1", listOf("avif"))))
	}

	@ParameterizedTest
	@CsvSource(
		"image/heic, 27, false", "image/heic, 28, true", "image/heif, 28, true", "image/avif, 36, false", "image/avif, 37, false",
		"image/jpeg, 37, false", "image/png, 37, false", "'', 37, false",
	)
	fun `the decoder supports HEIF only`(mimeType: String, sdk: Int, supported: Boolean) {
		assertEquals(supported, HeifTiles.supportsMimeType(mimeType, sdk))
	}

	// container rotation to orientation

	@ParameterizedTest
	@CsvSource("0, 1", "90, 6", "180, 3", "270, 8", "' 90', 6")
	fun `the retriever's rotation maps to the orientation the platform preview uses`(rotation: String, orientation: Int) {
		assertEquals(orientation, HeifTiles.orientationForRotation(rotation))
	}

	@ParameterizedTest
	@ValueSource(strings = ["", "45", "-90", "360", "1", "90.0", "abc"])
	fun `a malformed rotation gives no orientation`(rotation: String) {
		assertNull(HeifTiles.orientationForRotation(rotation))
	}

	@Test
	fun `an absent rotation gives no orientation`() {
		assertNull(HeifTiles.orientationForRotation(null))
	}

	/**
	 * `irot` is counter-clockwise in units of 90 degrees; the platform reports `360 - 90 * irot` clockwise (AOSP
	 * `ItemTable`), and its HEIF preview turns 90 clockwise to right-top, EXIF 6 (`SkHeifCodec`). The rotated iPhone
	 * photo (stored 5712 x 4284, `irot` 3, EXIF 6) must come out as a portrait 4284 x 5712 turned 90 clockwise.
	 */
	@Test
	fun `irot 3 of the rotated iPhone photo is a quarter turn clockwise to portrait`() {
		val orientation = HeifTiles.orientationForRotation(platformRotation(irot = 3))

		assertEquals(6, orientation)
		val helper = ExifOrientationHelper(orientation!!)
		assertEquals(90, helper.rotationDegrees)
		assertFalse(helper.isFlipped)
		val shown = helper.applyToImageInfo(ImageInfo(5712, 4284, "image/heif")).size
		assertEquals(IntSizeCompat(4284, 5712), shown)
		// clockwise: the top left of the picture is the bottom left of the stored pixels
		assertEquals(IntRectCompat(0, 4283, 1, 4284), helper.applyToRect(IntRectCompat(0, 0, 1, 1), shown, reverse = true))
	}

	@ParameterizedTest
	@CsvSource("0, 1", "1, 8", "2, 3", "3, 6")
	fun `every irot angle comes out as the turn the platform preview makes`(irot: Int, orientation: Int) {
		assertEquals(orientation, HeifTiles.orientationForRotation(platformRotation(irot)))
	}

	@Test
	fun `the upright iPhone photo stays as stored`() {
		val orientation = HeifTiles.orientationForRotation(platformRotation(irot = 0))!!

		assertEquals(IntSizeCompat(4284, 5712), ExifOrientationHelper(orientation).applyToImageInfo(ImageInfo(4284, 5712, "image/heif")).size)
	}

	@Test
	fun `a failed orientation read gives no tiles`() {
		val source = VaultImageSource({ throw AssertionError("must not be opened") })
		val decoder = HeifRegionDecoder(source, readOrientation = { throw IOException() })

		assertThrows<IOException> { decoder.getImageInfo() }
	}

	@Test
	fun `a copy keeps the image info and reads nothing again`() {
		val source = VaultImageSource({ throw AssertionError("must not be opened") })
		val info = ImageInfo(4, 6, "image/heif")
		val decoder = HeifRegionDecoder(source, info, 6, readOrientation = { throw AssertionError("must not be read") })

		assertEquals(info, decoder.copy().getImageInfo())
		assertEquals(decoder, decoder.copy())
	}

	@ParameterizedTest
	@ValueSource(ints = [1, 3, 6, 8])
	fun `a copy keeps the orientation`(orientation: Int) {
		val source = VaultImageSource({ throw AssertionError("must not be opened") })
		val decoder = HeifRegionDecoder(source, ImageInfo(4, 6, "image/heif"), orientation, readOrientation = { throw AssertionError("must not be read") })

		assertEquals(orientation, (decoder.copy() as HeifRegionDecoder).tileOrientation)
		assertEquals(orientation, (decoder.copy().copy() as HeifRegionDecoder).tileOrientation)
	}

	// closing

	@Test
	fun `a decoder that starts after its source was released opens nothing`() {
		val source = VaultImageSource({ throw AssertionError("must not be opened") })
		source.release()
		val decoder = HeifRegionDecoder(source, ImageInfo(4, 6, "image/heif"), 6)

		assertThrows<IOException> { decoder.prepare() }
		assertThrows<IOException> { decoder.decodeRegion(IntRectCompat(0, 0, 1, 1), 1) }
		assertEquals(0, source.openDecoders.size)
	}

	@Test
	fun `a decoder whose stream cannot be opened leaves nothing registered`() {
		val source = VaultImageSource({ throw IOException() })
		val decoder = HeifRegionDecoder(source, ImageInfo(4, 6, "image/heif"), 6)

		assertThrows<IOException> { decoder.prepare() }
		assertEquals(0, source.openDecoders.size)
		// closed for good: a later call does not open again
		assertThrows<IOException> { decoder.prepare() }
	}

	@Test
	fun `releasing a source closes what is still open, off the calling thread`() {
		val queued = mutableListOf<Runnable>()
		val source = VaultImageSource({ InputStream.nullInputStream() }, closer = Executor { queued.add(it) })
		val first = CountingCloseable()
		val second = CountingCloseable()
		assertTrue(source.openDecoders.add(first))
		assertTrue(source.openDecoders.add(second))
		source.openDecoders.remove(second)

		source.release()

		assertEquals(0, first.closed)
		queued.forEach { it.run() }
		assertEquals(1, first.closed)
		assertEquals(0, second.closed)
		assertFalse(source.openDecoders.add(CountingCloseable()))
		assertEquals(0, source.openDecoders.size)
	}

	@Test
	fun `releasing a source with nothing open schedules nothing`() {
		val source = VaultImageSource({ InputStream.nullInputStream() }, closer = Executor { throw AssertionError("nothing to close") })

		source.release()
		source.release()
	}

	// geometry of the eight orientations

	@ParameterizedTest
	@CsvSource("1, 6, 4", "2, 6, 4", "3, 6, 4", "4, 6, 4", "5, 4, 6", "6, 4, 6", "7, 4, 6", "8, 4, 6")
	fun `the reported size is the turned size`(orientation: Int, width: Int, height: Int) {
		val reported = ExifOrientationHelper(orientation).applyToImageInfo(ImageInfo(STORED.width, STORED.height, "image/heif"))

		assertEquals(IntSizeCompat(width, height), reported.size)
		assertEquals("image/heif", reported.mimeType)
	}

	@ParameterizedTest
	@ValueSource(ints = [1, 2, 3, 4, 5, 6, 7, 8])
	fun `every shown pixel maps back to the stored pixel the EXIF orientation defines`(orientation: Int) {
		val helper = ExifOrientationHelper(orientation)
		val shown = helper.applyToSize(STORED)
		for (x in 0 until shown.width) {
			for (y in 0 until shown.height) {
				val stored = helper.applyToRect(IntRectCompat(x, y, x + 1, y + 1), shown, reverse = true)
				val (sx, sy) = storedPixel(orientation, x, y)
				assertEquals(IntRectCompat(sx, sy, sx + 1, sy + 1), stored, "orientation $orientation, shown pixel $x,$y")
			}
		}
	}

	@ParameterizedTest
	@ValueSource(ints = [1, 2, 3, 4, 5, 6, 7, 8])
	fun `a shown region maps to the stored region that holds exactly its pixels`(orientation: Int) {
		val helper = ExifOrientationHelper(orientation)
		val shown = helper.applyToSize(STORED)
		val regions = listOf(
			IntRectCompat(0, 0, shown.width, shown.height),
			IntRectCompat(1, 0, 3, 2),
			IntRectCompat(0, 1, shown.width, shown.height - 1),
			IntRectCompat(shown.width - 2, shown.height - 3, shown.width, shown.height),
		)
		regions.forEach { region ->
			val pixels = (region.left until region.right).flatMap { x -> (region.top until region.bottom).map { y -> storedPixel(orientation, x, y) } }
			val expected = IntRectCompat(pixels.minOf { it.first }, pixels.minOf { it.second }, pixels.maxOf { it.first } + 1, pixels.maxOf { it.second } + 1)

			assertEquals(expected, helper.applyToRect(region, shown, reverse = true), "orientation $orientation, region $region")
			assertEquals(region.width * region.height, expected.width * expected.height)
		}
	}

	@Test
	fun `the half turn maps the top left of the picture to the bottom right of the stored pixels`() {
		val helper = ExifOrientationHelper(3)

		assertEquals(IntRectCompat(4, 2, 6, 4), helper.applyToRect(IntRectCompat(0, 0, 2, 2), STORED, reverse = true))
	}

	private class CountingCloseable : AutoCloseable {

		var closed = 0

		override fun close() {
			closed++
		}
	}

	private companion object {

		val STORED = IntSizeCompat(6, 4)

		/** What the platform reports for an `irot` angle: AOSP `ItemTable`, `360 - 90 * angle` clockwise, unset for 0. */
		fun platformRotation(irot: Int): String = if (irot == 0) "0" else (360 - 90 * irot).toString()

		/** The stored pixel shown at (x, y), from the EXIF definitions (stored image [STORED]). */
		fun storedPixel(orientation: Int, x: Int, y: Int): Pair<Int, Int> {
			val w = STORED.width
			val h = STORED.height
			return when (orientation) {
				1 -> x to y
				2 -> (w - 1 - x) to y
				3 -> (w - 1 - x) to (h - 1 - y)
				4 -> x to (h - 1 - y)
				5 -> y to x
				6 -> y to (h - 1 - x)
				7 -> (w - 1 - y) to (h - 1 - x)
				8 -> (w - 1 - y) to x
				else -> throw IllegalArgumentException()
			}
		}

		fun ftyp(major: String, compatible: List<String>): ByteArray {
			val brands = listOf(major) + compatible
			val out = ByteArrayOutputStream()
			val size = 16 + 4 * brands.size
			out.write(byteArrayOf((size ushr 24).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte()))
			out.write("ftyp".toByteArray())
			out.write(major.toByteArray())
			out.write(ByteArray(4))
			brands.forEach { out.write(it.toByteArray()) }
			return out.toByteArray().copyOf(100)
		}
	}
}
