package org.cryptomator.presentation.presenter

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock

class ImagePreviewPresenterTest {

	private val inTest = ImagePreviewPresenter(mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock())

	@Test
	fun `initPageIndexes makes one page per image on a fresh start`() {
		inTest.initPageIndexes(4)

		assertEquals(listOf(0, 1, 2, 3), inTest.pageIndexes)
	}

	@Test
	fun `initPageIndexes keeps the pages restored after a rotation`() {
		inTest.pageIndexes = arrayListOf(0, 2, 3)

		inTest.initPageIndexes(4)

		assertEquals(listOf(0, 2, 3), inTest.pageIndexes)
	}

	@Test
	fun `initPageIndexes starts over when the restored pages do not fit the images`() {
		inTest.pageIndexes = arrayListOf(0, 4)

		inTest.initPageIndexes(4)

		assertEquals(listOf(0, 1, 2, 3), inTest.pageIndexes)
	}

	@Test
	fun `initPageIndexes starts over when nothing was restored`() {
		inTest.pageIndexes = arrayListOf()

		inTest.initPageIndexes(2)

		assertEquals(listOf(0, 1), inTest.pageIndexes)
	}
}
