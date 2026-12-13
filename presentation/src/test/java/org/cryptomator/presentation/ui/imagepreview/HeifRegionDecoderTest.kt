package org.cryptomator.presentation.ui.imagepreview

import com.github.panpf.zoomimage.subsampling.ImageInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException

class HeifRegionDecoderTest {

	@Test
	fun `without a container rotation there are no tiles and nothing is opened`() {
		val source = VaultImageSource({ throw AssertionError("must not be opened") }, heifOrientation = null)

		assertThrows<IOException> { HeifRegionDecoder(source).getImageInfo() }
	}

	@Test
	fun `a copy keeps the image info and opens nothing`() {
		val source = VaultImageSource({ throw AssertionError("must not be opened") }, heifOrientation = 6)
		val info = ImageInfo(4, 6, "image/heif")

		assertEquals(info, HeifRegionDecoder(source, info).copy().getImageInfo())
	}
}
