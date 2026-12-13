package org.cryptomator.presentation.ui.adapter

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class BrowseFilesGridGeometryTest {

	private val margin = 16f
	private val wideMargin = 64f
	private val wideFrom = 820f
	private val gap = 8f
	private val minCell = 104f

	private fun marginFor(width: Float) = BrowseFilesGridGeometry.margin(width, margin, wideMargin, wideFrom)

	private fun columnsFor(width: Float) = BrowseFilesGridGeometry.columns(width, marginFor(width), gap, minCell)

	@ParameterizedTest
	@CsvSource(
		"360, 3",
		"411, 3",
		"600, 5",
		"819, 7",
		"820, 6",
		"840, 6",
		"918, 7",
		"1280, 10"
	)
	fun testColumnsFromDesign(width: Float, columns: Int) {
		assertThat(columnsFor(width), `is`(columns))
	}

	@Test
	fun testWideMarginFrom820() {
		assertThat(marginFor(819f), `is`(16f))
		assertThat(marginFor(820f), `is`(64f))
	}

	@Test
	fun testAtLeastOneColumn() {
		assertThat(columnsFor(0f), `is`(1))
		assertThat(columnsFor(100f), `is`(1))
	}

	@Test
	fun testCellsNeverNarrowerThanMinimum() {
		for (width in 120..2000) {
			val w = width.toFloat()
			val columns = columnsFor(w)
			val cell = (w - 2 * marginFor(w) - (columns - 1) * gap) / columns
			if (cell < minCell) {
				assertThat("one column even when narrow, width $width", columns, `is`(1))
			}
		}
	}

	@Test
	fun testCellOf411IsAbout121() {
		val spacing = BrowseFilesGridGeometry.spacing(16, 8)
		val cell = (411f - spacing.paddingLeft - spacing.paddingRight) / 3 - spacing.cellLeft - spacing.cellRight
		assertThat(cell, `is`(121f))
	}

	// 411dp at 2.625 pixels per dp: the left edges QA measures are 16 / 145.1 / 274.3dp
	@Test
	fun testCellsOf411dpInPixels() {
		val cells = cells(1080, 3, BrowseFilesGridGeometry.spacing(42, 21))
		assertThat(cells.map { it.first }, `is`(listOf(42, 381, 720)))
		assertThat(cells.map { it.second - it.first }, `is`(listOf(318, 318, 318)))
	}

	@ParameterizedTest
	@CsvSource(
		"1080, 3, 42, 21",
		"1080, 3, 32, 16",
		"720, 3, 32, 16",
		"1600, 5, 42, 21",
		"2400, 7, 168, 21",
		"2400, 6, 168, 21",
		"3360, 10, 168, 21",
		"500, 1, 42, 21"
	)
	fun testSpacingGivesEdgesGapsAndEqualCells(width: Int, columns: Int, margin: Int, gap: Int) {
		val cells = cells(width, columns, BrowseFilesGridGeometry.spacing(margin, gap))
		assertThat(cells.first().first, `is`(margin))
		assertThat(width - cells.last().second, `is`(margin))
		for (column in 0 until columns - 1) {
			assertThat(cells[column + 1].first - cells[column].second, `is`(gap))
		}
		val widths = cells.map { it.second - it.first }
		assertThat(widths.max() - widths.min() <= 1, `is`(true))
	}

	@Test
	fun testSpacingIsTheSameForEveryCell() {
		val narrow = BrowseFilesGridGeometry.spacing(16, 8)
		val wide = BrowseFilesGridGeometry.spacing(64, 8)
		assertThat(narrow.cellLeft to narrow.cellRight, `is`(wide.cellLeft to wide.cellRight))
		assertThat(narrow.cellLeft + narrow.cellRight, `is`(8))
	}

	/** Left and right edges of the cells as GridLayoutManager places them: equal spans of the width inside the padding, less the offsets. */
	private fun cells(width: Int, columns: Int, spacing: BrowseFilesGridGeometry.Spacing): List<Pair<Int, Int>> {
		val total = width - spacing.paddingLeft - spacing.paddingRight
		val borders = IntArray(columns + 1)
		val perSpan = total / columns
		val remainder = total % columns
		var additional = 0
		for (i in 1..columns) {
			var size = perSpan
			additional += remainder
			if (additional > 0 && columns - additional < remainder) {
				size += 1
				additional -= columns
			}
			borders[i] = borders[i - 1] + size
		}
		return (0 until columns).map { spacing.paddingLeft + borders[it] + spacing.cellLeft to spacing.paddingLeft + borders[it + 1] - spacing.cellRight }
	}
}
