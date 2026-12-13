package org.cryptomator.presentation.ui.imagepreview

import com.github.panpf.zoomimage.subsampling.ImageInfo
import com.github.panpf.zoomimage.subsampling.internal.AndroidRegionDecoder
import com.github.panpf.zoomimage.subsampling.internal.ExifOrientationHelper
import com.github.panpf.zoomimage.subsampling.internal.applyToImageInfo
import com.github.panpf.zoomimage.subsampling.internal.checkImageInfo
import android.util.Log
import com.github.panpf.zoomimage.util.IntSizeCompat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.Mockito
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream

/**
 * PNG files with an `eXIf` chunk: the orientation reader of the preview, and the size and aspect checks ZoomImage
 * makes before it accepts tiles for a preview turned on the second path.
 */
class PngOrientationTest {

	@ParameterizedTest
	@ValueSource(ints = [1, 2, 3, 4, 5, 6, 7, 8])
	fun `the orientation of a PNG eXIf chunk is read`(orientation: Int) {
		val png = png(width = 3, height = 2, orientation = orientation)
		assertEquals(orientation, readOrientation { ByteArrayInputStream(png) })
	}

	@Test
	fun `a PNG without an eXIf chunk is as stored`() {
		val png = png(width = 3, height = 2, orientation = null)
		assertEquals(1, readOrientation { ByteArrayInputStream(png) })
	}

	@Test
	fun `a stream that cannot be opened is as stored`() {
		assertEquals(1, readOrientation { throw IOException() })
	}

	@Test
	fun `bytes that are no image are as stored`() {
		assertEquals(1, readOrientation { ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9)) })
	}

	@Test
	fun `a cut-off PNG is as stored`() {
		val png = png(width = 3, height = 2, orientation = 6)
		assertEquals(1, readOrientation { ByteArrayInputStream(png.copyOf(20)) })
	}

	/**
	 * The second path turns the preview by the orientation, so its size is the turned size fitted into the screen;
	 * ZoomImage turns the stored size by the same orientation. Square and near-square images included.
	 */
	@ParameterizedTest
	@CsvSource(
		"4000, 3000", "3000, 4000", "3000, 3000", "3000, 2999", "2999, 3000", "3001, 3000", "3000, 2998", "12000, 900", "900, 12000"
	)
	fun `ZoomImage accepts the turned preview of a PNG for tiles`(width: Int, height: Int) {
		val screen = PixelSize(1080, 2400)
		val raw = PixelSize(width, height)
		(1..8).forEach { orientation ->
			val original = PreviewGeometry.orientedSize(raw, orientation)
			val preview = PreviewGeometry.fitInside(original, PreviewGeometry.previewBox(screen, tilesSupported = true))
			val imageInfo = ExifOrientationHelper(orientation).applyToImageInfo(ImageInfo(width, height, "image/png"))

			assertEquals(IntSizeCompat(original.width, original.height), imageInfo.size, "orientation $orientation")
			assertDoesNotThrow("orientation $orientation") {
				checkImageInfo(imageInfo, AndroidRegionDecoder.Factory(), IntSizeCompat(preview.width, preview.height))
			}
		}
	}

	/**
	 * androidx `ExifInterface` asks `android.util.Log.isLoggable` once when its class loads; the JVM test stubs the
	 * platform class, so `Log` answers "not loggable" here, as it does on a phone without debug logging.
	 */
	private fun readOrientation(open: () -> InputStream): Int = Mockito.mockStatic(Log::class.java).use { readExifOrientation(open) }

	/** A small valid RGB PNG; with an `eXIf` chunk before the image data when [orientation] is given. */
	private fun png(width: Int, height: Int, orientation: Int?): ByteArray {
		val out = ByteArrayOutputStream()
		out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
		chunk(out, "IHDR", bytes { writeInt(width); writeInt(height); writeByte(8); writeByte(2); writeByte(0); writeByte(0); writeByte(0) })
		if (orientation != null) {
			// big-endian TIFF header, one IFD entry: Orientation (0x0112), SHORT, count 1
			chunk(out, "eXIf", bytes {
				writeBytes("MM"); writeShort(42); writeInt(8)
				writeShort(1)
				writeShort(0x0112); writeShort(3); writeInt(1); writeShort(orientation); writeShort(0)
				writeInt(0)
			})
		}
		val pixels = ByteArrayOutputStream()
		DeflaterOutputStream(pixels).use { deflater ->
			repeat(height) {
				deflater.write(0)
				deflater.write(ByteArray(width * 3) { 0x7F })
			}
		}
		chunk(out, "IDAT", pixels.toByteArray())
		chunk(out, "IEND", ByteArray(0))
		return out.toByteArray()
	}

	private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
		val typeBytes = type.toByteArray(Charsets.US_ASCII)
		val crc = CRC32().apply { update(typeBytes); update(data) }
		DataOutputStream(out).apply {
			writeInt(data.size)
			write(typeBytes)
			write(data)
			writeInt(crc.value.toInt())
			flush()
		}
	}

	private fun bytes(block: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().also { DataOutputStream(it).apply(block).flush() }.toByteArray()
}
