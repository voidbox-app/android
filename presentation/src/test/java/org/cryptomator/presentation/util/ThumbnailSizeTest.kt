package org.cryptomator.presentation.util

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.not
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test

class ThumbnailSizeTest {

	@Test
	fun testSizesInPixels() {
		assertThat(ThumbnailSize.LIST.px, `is`(192))
		assertThat(ThumbnailSize.GRID.px, `is`(384))
	}

	@Test
	fun testGridFallsBackToListThumbnail() {
		assertThat(ThumbnailSize.GRID.lookupOrder(), `is`(listOf(ThumbnailSize.GRID, ThumbnailSize.LIST)))
	}

	@Test
	fun testListNeverShowsGridThumbnail() {
		assertThat(ThumbnailSize.LIST.lookupOrder(), `is`(listOf(ThumbnailSize.LIST)))
	}

	@Test
	fun testGridCellAcceptsItsOwnSizeAlways() {
		assertThat(ThumbnailSize.GRID.accepts(ThumbnailSize.GRID, null), `is`(true))
		assertThat(ThumbnailSize.GRID.accepts(ThumbnailSize.GRID, ThumbnailSize.LIST), `is`(true))
		assertThat(ThumbnailSize.GRID.accepts(ThumbnailSize.GRID, ThumbnailSize.GRID), `is`(true))
	}

	@Test
	fun testGridCellTakesListThumbnailOnlyInPlaceOfTheIcon() {
		assertThat(ThumbnailSize.GRID.accepts(ThumbnailSize.LIST, null), `is`(true))
		assertThat(ThumbnailSize.GRID.accepts(ThumbnailSize.LIST, ThumbnailSize.GRID), `is`(false))
		assertThat(ThumbnailSize.GRID.accepts(ThumbnailSize.LIST, ThumbnailSize.LIST), `is`(false))
	}

	@Test
	fun testListRowRefusesGridThumbnail() {
		assertThat(ThumbnailSize.LIST.accepts(ThumbnailSize.GRID, null), `is`(false))
		assertThat(ThumbnailSize.LIST.accepts(ThumbnailSize.LIST, null), `is`(true))
	}

	@Test
	fun testListNameInputUnchangedSoStoredThumbnailsStayValid() {
		assertThat(ThumbnailSize.LIST.nameInput("/a/b.jpg", 1700000000000L, 1234L), `is`("/a/b.jpg|1700000000000|1234"))
		assertThat(ThumbnailSize.LIST.nameInput("/a/b.jpg", null, null), `is`("/a/b.jpg|null|null"))
	}

	@Test
	fun testGridNameInputDiffersFromList() {
		val list = ThumbnailSize.LIST.nameInput("/a/b.jpg", 1700000000000L, 1234L)
		val grid = ThumbnailSize.GRID.nameInput("/a/b.jpg", 1700000000000L, 1234L)
		assertThat(grid, not(list))
		assertThat(grid, `is`("/a/b.jpg|1700000000000|1234|384"))
	}
}
