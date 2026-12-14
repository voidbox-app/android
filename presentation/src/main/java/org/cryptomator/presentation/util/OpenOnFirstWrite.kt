package org.cryptomator.presentation.util

import java.io.OutputStream

/**
 * Workaround: the data sink of a download into the decrypted cache. The target is opened on the first write, so a
 * download that never runs, or fails before it writes (for example because the vault was locked meanwhile), leaves no
 * file behind; [close] closes only what was opened and never creates the file. Opening and closing are synchronised:
 * the target is opened once and the stream that is opened is the one that is closed.
 */
internal class OpenOnFirstWrite(private val open: () -> OutputStream) : OutputStream() {

	private var target: OutputStream? = null

	override fun write(b: Int) {
		target().write(b)
	}

	override fun write(b: ByteArray, off: Int, len: Int) {
		target().write(b, off, len)
	}

	@Synchronized
	override fun flush() {
		target?.flush()
	}

	@Synchronized
	override fun close() {
		target?.close()
	}

	@Synchronized
	private fun target(): OutputStream = target ?: open().also { target = it }
}
