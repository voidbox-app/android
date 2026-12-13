package org.cryptomator.presentation.util

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.math.roundToInt

class VideoFrameBoxTest {

	@ParameterizedTest
	@CsvSource(
		"384, 1920, 1080, 683",
		"384, 1080, 1920, 683",
		"192, 1920, 1080, 342",
		"384, 3840, 2160, 683",
		"384, 1440, 1440, 384",
		"384, 1280, 960, 512",
		"192, 2560, 1080, 456"
	)
	fun testBoxFollowsTheLongSide(px: Int, width: Int, height: Int, box: Int) {
		assertThat(VideoFrameBox.side(px, width, height), `is`(box))
	}

	@ParameterizedTest
	@CsvSource(
		"384, 1920, 1080",
		"384, 1080, 1920",
		"192, 1920, 1080",
		"384, 1280, 720",
		"384, 2560, 1080",
		"192, 640, 480"
	)
	fun testShortSideOfFittedFrameReachesPx(px: Int, width: Int, height: Int) {
		val box = VideoFrameBox.side(px, width, height)
		// the frame is scaled to fit the square box, keeping its proportions
		val scale = box.toDouble() / maxOf(width, height)
		val short = (minOf(width, height) * scale).roundToInt()
		assertThat(short >= px, `is`(true))
	}

	@Test
	fun testSmallClipsAreNotEnlarged() {
		assertThat(VideoFrameBox.side(384, 480, 270), `is`(480))
		assertThat(VideoFrameBox.side(384, 320, 240), `is`(320))
		assertThat(VideoFrameBox.side(192, 176, 144), `is`(176))
	}

	@Test
	fun testUnknownSizeFallsBackToTwicePx() {
		assertThat(VideoFrameBox.side(384, null, null), `is`(768))
		assertThat(VideoFrameBox.side(192, 1920, null), `is`(384))
		assertThat(VideoFrameBox.side(384, 0, 1080), `is`(768))
		assertThat(VideoFrameBox.side(384, -1, -1), `is`(768))
	}
}
