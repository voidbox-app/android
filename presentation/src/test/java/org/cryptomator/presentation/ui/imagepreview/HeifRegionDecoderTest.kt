package org.cryptomator.presentation.ui.imagepreview

import com.github.panpf.zoomimage.subsampling.ImageInfo
import com.github.panpf.zoomimage.subsampling.ImageSource
import com.github.panpf.zoomimage.subsampling.SubsamplingImage
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.mock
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

	/**
	 * The page hands its source to `setSubsamplingImage(ImageSource)`, which in ZoomImage 1.7.0 wraps it the way the
	 * library's own `SubsamplingImage(ImageSource)` does. If a later version wraps a source differently, the factory
	 * would stop taking vault HEIF images without any error; this test fails instead.
	 */
	@Test
	fun `the factory takes a vault image with a container rotation, wrapped as ZoomImage wraps a source`() {
		val source = VaultImageSource({ throw AssertionError("must not be opened") }, heifOrientation = 6)

		assertTrue(runBlocking { HeifRegionDecoder.Factory().accept(SubsamplingImage(source)) })
	}

	@Test
	fun `the factory leaves a vault image without a container rotation and any other source to ZoomImage`() {
		val unturned = VaultImageSource({ throw AssertionError("must not be opened") }, heifOrientation = null)

		assertFalse(runBlocking { HeifRegionDecoder.Factory().accept(SubsamplingImage(unturned)) })
		assertFalse(runBlocking { HeifRegionDecoder.Factory().accept(SubsamplingImage(mock<ImageSource>())) })
	}
}
