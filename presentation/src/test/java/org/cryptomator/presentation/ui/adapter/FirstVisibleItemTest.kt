package org.cryptomator.presentation.ui.adapter

import org.cryptomator.presentation.ui.adapter.FirstVisibleItem.NONE
import org.cryptomator.presentation.ui.adapter.FirstVisibleItem.positionToKeep
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test

class FirstVisibleItemTest {

	private val before = listOf("a", "b", "c", "d", "e", "f", "g")

	@Test
	fun testInsertAboveKeepsTheFirstVisibleItem() {
		// "d" was first visible; a folder sorted first moves it from 3 to 4
		assertThat(positionToKeep(before, listOf("0") + before, 3, atTop = false), `is`(4))
	}

	@Test
	fun testInsertBelowKeepsItsPosition() {
		assertThat(positionToKeep(before, before + "z", 3, atTop = false), `is`(3))
	}

	@Test
	fun testRemoveAboveKeepsTheFirstVisibleItem() {
		assertThat(positionToKeep(before, before - "a" - "b", 3, atTop = false), `is`(1))
	}

	@Test
	fun testRemovedFirstVisibleItemGivesWayToTheNextOne() {
		assertThat(positionToKeep(before, before - "d" - "e", 3, atTop = false), `is`(3))
		assertThat(positionToKeep(before, before - "c" - "d", 3, atTop = false), `is`(2))
	}

	@Test
	fun testAtTheTopTheViewStaysAtTheTop() {
		assertThat(positionToKeep(before, listOf("0") + before, 0, atTop = true), `is`(0))
		assertThat(positionToKeep(before, before - "a", 0, atTop = true), `is`(0))
	}

	@Test
	fun testWhenEverythingFromTheFirstVisibleOnIsRemovedTheLastStays() {
		assertThat(positionToKeep(before, listOf("a", "b"), 3, atTop = false), `is`(1))
	}

	@Test
	fun testNothingToKeep() {
		// a replace: nothing inserted or removed
		assertThat(positionToKeep(before, before, 3, atTop = false), `is`(NONE))
		assertThat(positionToKeep(before, emptyList(), 3, atTop = false), `is`(NONE))
		assertThat(positionToKeep(before, before + "z", -1, atTop = false), `is`(NONE))
	}
}
