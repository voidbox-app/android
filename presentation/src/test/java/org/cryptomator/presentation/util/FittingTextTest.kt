package org.cryptomator.presentation.util

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test

class FittingTextTest {

	@Test
	fun testCutAtStartKeepsTheFullPathWhenItFits() {
		assertThat(FittingText.cutAtStart(PATH, SEP, fitsIn(200)), `is`("Documents › Work › Client projects archive › Quarterly reports 2025 › Final signed versions"))
	}

	@Test
	fun testCutAtStartDropsLeadingPartsAndKeepsTheLastWhole() {
		assertThat(FittingText.cutAtStart(PATH, SEP, fitsIn(50)), `is`("… › Quarterly reports 2025 › Final signed versions"))
		assertThat(FittingText.cutAtStart(PATH, SEP, fitsIn(25)), `is`("… › Final signed versions"))
	}

	@Test
	fun testCutAtStartReturnsEllipsisAndLastPartWhenNothingFits() {
		assertThat(FittingText.cutAtStart(PATH, SEP, fitsIn(5)), `is`("… › Final signed versions"))
	}

	@Test
	fun testCutAtStartLeavesASinglePartAsItIs() {
		assertThat(FittingText.cutAtStart(listOf("Documents"), SEP, fitsIn(3)), `is`("Documents"))
	}

	@Test
	fun testCutToFitLeavesAWholeTextThatFitsUncut() {
		var cuts = 0
		val result = FittingText.cutToFit(9f, { cuts++; "" }, { it.length.toFloat() }, "photo.jpg")

		assertThat(result.toString(), `is`("photo.jpg"))
		assertThat(cuts, `is`(0))
	}

	@Test
	fun testCutToFitKeepsAResultThatFits() {
		val result = FittingText.cutToFit(10f, { width -> NAME.take(width.toInt()) }, { it.length.toFloat() })

		assertThat(result.toString(), `is`("IMG_202601"))
		// a whole text that does not fit is cut
		assertThat(FittingText.cutToFit(5f, middleCut("abcdefghij"), { it.length.toFloat() }, "abcdefghij").toString(), `is`("ab…ij"))
	}

	@Test
	fun testCutToFitCutsAgainWhenTheCutResultMeasuresWiderThanAsked() {
		// a cut text measures 2 wider than its characters, as when shaping changes next to the ellipsis
		val widths = mutableListOf<Float>()
		val cut = { width: Float -> widths.add(width); NAME.take(width.toInt()) }
		val measure = { text: CharSequence -> text.length + if (text.length < NAME.length) 2f else 0f }

		val result = FittingText.cutToFit(10f, cut, measure)

		assertThat(result.toString(), `is`("IMG_2026"))
		assertThat(measure(result) <= 10f, `is`(true))
		assertThat(widths, `is`(listOf(10f, 8f)))

		// as with Arabic, where a letter next to "…" takes a wider form than it had inside the whole name
		val text = "abcdefghijklmnop"
		val widerWhenCut = { it: CharSequence -> if (it.contains("…")) it.length + 2f else it.length.toFloat() }
		val middle = FittingText.cutToFit(9f, middleCut(text), widerWhenCut, text)
		assertThat(widerWhenCut(middle) <= 9f, `is`(true))
		assertThat(middle.toString(), `is`("abc…nop"))
	}

	@Test
	fun testCutToFitStopsAfterTheLastCutAndReturnsItsResult() {
		var cuts = 0
		val result = FittingText.cutToFit(10f, { width -> cuts++; NAME.take(width.toInt()) }, { it.length + 100f })

		assertThat(cuts <= FittingText.MAX_CUTS, `is`(true))
		assertThat(result.isNotEmpty(), `is`(true))

		var wholeCuts = 0
		val tooWide = FittingText.cutToFit(5f, { wholeCuts++; "too wide" }, { 100f }, "abcdefghij")
		assertThat(tooWide.toString(), `is`("too wide"))
		assertThat(wholeCuts <= FittingText.MAX_CUTS, `is`(true))
	}

	@Test
	fun testCutToFitReturnsAnEmptyResultAsItIs() {
		assertThat(FittingText.cutToFit(1f, { "" }, { 50f }).toString(), `is`(""))
	}

	private fun fitsIn(length: Int): (String) -> Boolean = { it.length <= length }

	// keeps as many characters as the width holds, start and end, with "…" in the middle
	private fun middleCut(text: String): (Float) -> CharSequence = { width ->
		val keep = (width.toInt() - 1).coerceAtLeast(0)
		val end = keep / 2
		text.take(keep - end) + "…" + text.takeLast(end)
	}

	companion object {

		private const val SEP = " › "
		private const val NAME = "IMG_20260103_101544.jpg"
		private val PATH = listOf("Documents", "Work", "Client projects archive", "Quarterly reports 2025", "Final signed versions")
	}
}
