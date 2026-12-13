package org.cryptomator.presentation.intent

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class ChooseCloudNodeSettingsTest {

	@Test
	fun testWithMovingNodesKeepsNameAndCount() {
		val settings = ChooseCloudNodeSettings.chooseCloudNodeSettings() //
			.withMovingNodes("photo.jpg", 3) //
			.selectingFolders() //
			.build()

		assertThat(settings.movingNodeName(), `is`("photo.jpg"))
		assertThat(settings.movingNodeCount(), `is`(3))
	}

	@Test
	fun testWithoutMovingNodesHasNoNameAndZeroCount() {
		val settings = ChooseCloudNodeSettings.chooseCloudNodeSettings().selectingFolders().build()

		assertThat(settings.movingNodeName(), `is`(nullValue()))
		assertThat(settings.movingNodeCount(), `is`(0))
	}

	@Test
	fun testWithMovingNodesRejectsMissingName() {
		assertThrows(IllegalArgumentException::class.java) {
			ChooseCloudNodeSettings.chooseCloudNodeSettings().withMovingNodes(null, 1)
		}
	}

	@ParameterizedTest
	@ValueSource(ints = [0, -1])
	fun testWithMovingNodesRejectsCountBelowOne(count: Int) {
		assertThrows(IllegalArgumentException::class.java) {
			ChooseCloudNodeSettings.chooseCloudNodeSettings().withMovingNodes("photo.jpg", count)
		}
	}
}
