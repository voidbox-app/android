package org.cryptomator.presentation.ui.imagepreview

import com.github.panpf.zoomimage.util.Logger
import okio.buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream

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
		val first = VaultImageSource({ ByteArrayInputStream(byteArrayOf()) })
		val second = VaultImageSource({ ByteArrayInputStream(byteArrayOf()) })

		assertNotEquals(first.key, second.key)
		assertFalse(first.key.contains("/"))
		assertFalse(first.toString().contains("/"))
		assertEquals("VaultImageSource(${first.key})", first.toString())
	}

	@Test
	fun `the image source reads the stream it is given`() {
		val source = VaultImageSource({ ByteArrayInputStream(byteArrayOf(1, 2, 3)) })

		val bytes = source.openSource().buffer().use { it.readByteArray() }

		assertEquals(listOf<Byte>(1, 2, 3), bytes.toList())
	}
}
