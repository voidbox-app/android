package org.cryptomator.presentation.logging

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FileForLogTest {

	@Test
	fun aFileIsNamedByExtensionAndSizeOnly() {
		val known = describeFileForLog("Holiday in Paris.JPG", true, 2048)
		val unknown = describeFileForLog("Report.Johnsmith", false, null)

		assertTrue(known.contains(".jpg") && known.contains("2048"))
		assertFalse(known.contains("Holiday") || known.contains("Paris"))
		assertFalse(unknown.contains("Report") || unknown.contains("Johnsmith"))
	}
}
