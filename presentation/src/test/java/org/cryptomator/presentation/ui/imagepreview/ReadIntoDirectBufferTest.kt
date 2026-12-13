package org.cryptomator.presentation.ui.imagepreview

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.channels.ReadableByteChannel

/** The read that puts an animated file into memory for its drawable. */
class ReadIntoDirectBufferTest {

	@Test
	fun `a channel that delivers a few bytes per read is read to the end`() {
		val file = ByteArray(1000) { it.toByte() }

		val buffer = readIntoDirectBuffer(TrickleChannel(file, bytesPerRead = 7), file.size)

		assertTrue(buffer.isDirect)
		assertArrayEquals(file, buffer.remainingBytes())
	}

	@Test
	fun `a file shorter than its stated size gives the bytes it has`() {
		val file = ByteArray(10) { it.toByte() }

		val buffer = readIntoDirectBuffer(TrickleChannel(file, bytesPerRead = 3), 25)

		assertArrayEquals(file, buffer.remainingBytes())
	}

	private fun ByteBuffer.remainingBytes(): ByteArray = ByteArray(remaining()).also { get(it) }

	private class TrickleChannel(private val data: ByteArray, private val bytesPerRead: Int) : ReadableByteChannel {

		private var position = 0

		override fun read(dst: ByteBuffer): Int {
			if (position == data.size) {
				return -1
			}
			val count = minOf(bytesPerRead, dst.remaining(), data.size - position)
			dst.put(data, position, count)
			position += count
			return count
		}

		override fun isOpen(): Boolean = true

		override fun close() {
		}
	}
}
