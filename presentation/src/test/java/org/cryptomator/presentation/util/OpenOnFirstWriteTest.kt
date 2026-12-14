package org.cryptomator.presentation.util

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.FileOutputStream

class OpenOnFirstWriteTest {

	@Test
	fun `a sink closed without a write leaves no file`(@TempDir dir: File) {
		val copy = File(dir, "image.jpg")
		OpenOnFirstWrite { FileOutputStream(copy) }.close()
		assertFalse(copy.exists())
	}

	@Test
	fun `what is written reaches the file`(@TempDir dir: File) {
		val copy = File(dir, "image.jpg")
		OpenOnFirstWrite { FileOutputStream(copy) }.use { it.write(byteArrayOf(1, 2, 3)) }
		assertArrayEquals(byteArrayOf(1, 2, 3), copy.readBytes())
	}
}
