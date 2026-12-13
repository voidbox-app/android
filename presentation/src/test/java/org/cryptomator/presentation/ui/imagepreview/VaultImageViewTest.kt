package org.cryptomator.presentation.ui.imagepreview

import com.github.panpf.zoomimage.util.Logger
import okio.Buffer
import okio.buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class VaultImageViewTest {

	/** In unit tests `android.util.Log` throws, so any line that reached it would fail this test. */
	@Test
	fun `the viewer logger writes nothing at any level`() {
		val logger = silentViewerLogger()

		assertEquals(Logger.Level.Assert, logger.level)
		assertSame(SilentLogPipeline, logger.pipeline)
		Logger.Level.entries.forEach { level ->
			logger.log(level, "TileManager. loadTile. failed. 'content://provider/decrypted/holiday.jpg'")
			logger.log(level, RuntimeException("content://provider/decrypted/holiday.jpg"), "failed")
		}
		logger.level = Logger.Level.Verbose
		logger.e { "content://provider/decrypted/holiday.jpg" }
		logger.flush()
	}

	@Test
	fun `the image source names a counter only`() {
		val first = VaultImageSource({ ByteArrayInputStream(byteArrayOf()) }, heifOrientation = null)
		val second = VaultImageSource({ ByteArrayInputStream(byteArrayOf()) }, heifOrientation = null)

		assertNotEquals(first.key, second.key)
		assertFalse(first.key.contains("/"))
		assertEquals("VaultImageSource(${first.key})", first.toString())
	}

	/**
	 * Ending the source while no read runs closes the raw stream at once and leaves the okio buffer above it to its
	 * reader, whose next read sees the end of the stream.
	 */
	@Test
	fun `ending the source closes an idle stream once and its reader sees the end`() {
		val raw = ContentStream(ByteArray(20_000))
		val source = VaultImageSource({ raw }, heifOrientation = null)
		val reader = source.openSource().buffer()
		reader.require(10)

		source.end()

		assertEquals(1, raw.closed)
		assertTrue(reader.isOpen)
		assertThrows<EOFException> { reader.require(20_000) }
		reader.close()
		assertEquals(1, raw.closed)
	}

	/**
	 * A read that is running when the source ends is not cut: it returns its bytes, the stream is closed on the
	 * reader's thread right after, and the next read ends the stream without an exception.
	 */
	@Test
	fun `ending the source during a read closes the stream on the reader's thread after the read`() {
		val inRead = CountDownLatch(1)
		val mayReturn = CountDownLatch(1)
		val raw = object : ContentStream(ByteArray(100)) {
			override fun read(b: ByteArray, off: Int, len: Int): Int {
				inRead.countDown()
				check(mayReturn.await(5, TimeUnit.SECONDS)) { "the test did not let the read return" }
				return super.read(b, off, len)
			}
		}
		val stream = VaultImageSource({ raw }, heifOrientation = null).let { source -> source to source.openSource() }
		val results = mutableListOf<Long>()
		val reader = Thread {
			val buffer = Buffer()
			results.add(stream.second.read(buffer, 10))
			results.add(stream.second.read(buffer, 10))
		}
		reader.start()
		assertTrue(inRead.await(5, TimeUnit.SECONDS), "the read did not start")

		stream.first.end()
		assertEquals(0, raw.closed)
		mayReturn.countDown()
		reader.join(5_000)

		assertEquals(listOf(10L, -1L), results)
		assertEquals(1, raw.closed)
		assertSame(reader, raw.closedBy)
	}

	@Test
	fun `an ended source refuses to open until the page is visible again`() {
		val opened = mutableListOf<ContentStream>()
		val source = VaultImageSource({ ContentStream(byteArrayOf(4, 5)).also { opened.add(it) } }, heifOrientation = null)

		source.end()
		assertThrows<IOException> { source.openSource() }
		assertTrue(opened.isEmpty())

		source.resume()
		assertEquals(listOf<Byte>(4, 5), source.openSource().buffer().use { it.readByteArray() }.toList())
		assertEquals(1, opened.single().closed)
	}

	/** ZoomImage rethrows an unchecked exception of a close on a coroutine without a handler: it must not get one. */
	@Test
	fun `an unchecked exception of the provider's close does not leave the stream`() {
		val raw = object : ContentStream(byteArrayOf(1)) {
			override fun close() {
				super.close()
				throw IllegalStateException()
			}
		}
		val source = VaultImageSource({ raw }, heifOrientation = null)

		val stream = source.openSource()
		stream.close()
		stream.close()

		assertEquals(1, raw.closed)
	}

	/** Behaves like a content stream on a file: reads fail once it is closed. */
	private open class ContentStream(bytes: ByteArray) : ByteArrayInputStream(bytes) {

		var closed = 0
		var closedBy: Thread? = null

		override fun read(b: ByteArray, off: Int, len: Int): Int {
			if (closed > 0) {
				throw IOException()
			}
			return super.read(b, off, len)
		}

		override fun close() {
			closed++
			closedBy = Thread.currentThread()
		}
	}
}
