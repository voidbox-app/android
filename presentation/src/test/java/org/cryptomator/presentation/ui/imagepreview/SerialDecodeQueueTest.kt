package org.cryptomator.presentation.ui.imagepreview

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.ArrayDeque

class SerialDecodeQueueTest {

	private val background = ArrayDeque<Runnable>()
	private val inTest = SerialDecodeQueue({ background.add(it) }, { it.run() })

	private val ran = mutableListOf<String>()
	private val delivered = mutableListOf<String?>()
	private val released = mutableListOf<String>()

	private fun submit(name: String, first: Boolean = false, work: (() -> Boolean) -> String? = { name }): SerialDecodeQueue.Task<String> {
		return inTest.submit(first, work = { isCancelled ->
			ran += name
			work(isCancelled)
		}, release = { released += it }, onResult = { delivered += it })
	}

	private fun runBackground() {
		while (background.isNotEmpty()) {
			background.removeFirst().run()
		}
	}

	@Test
	fun `tasks run one after another in the order they came`() {
		submit("a")
		submit("b")
		submit("c")

		assertEquals(1, background.size)
		runBackground()

		assertEquals(listOf("a", "b", "c"), ran)
		assertEquals(listOf("a", "b", "c"), delivered)
	}

	@Test
	fun `a task for the visible page goes first`() {
		submit("neighbour")
		submit("visible", first = true)

		runBackground()

		assertEquals(listOf("visible", "neighbour"), ran)
	}

	@Test
	fun `moveToFront moves a waiting task in front`() {
		submit("a")
		val b = submit("b")

		b.moveToFront()
		runBackground()

		assertEquals(listOf("b", "a"), ran)
	}

	@Test
	fun `a task cancelled before it starts never runs and never delivers`() {
		val a = submit("a")
		submit("b")

		a.cancel()
		runBackground()

		assertEquals(listOf("b"), ran)
		assertEquals(listOf<String?>("b"), delivered)
		assertTrue(released.isEmpty())
	}

	@Test
	fun `a result that arrives after cancelling is released instead of delivered`() {
		lateinit var task: SerialDecodeQueue.Task<String>
		var sawCancel = false
		task = submit("a") { isCancelled ->
			task.cancel()
			sawCancel = isCancelled()
			"bitmap"
		}

		runBackground()

		assertTrue(sawCancel)
		assertTrue(delivered.isEmpty())
		assertEquals(listOf("bitmap"), released)
	}

	@Test
	fun `a failing task delivers null and the next one still runs`() {
		submit("broken") { throw OutOfMemoryError("message that must not go anywhere") }
		submit("next")

		runBackground()

		assertEquals(listOf("broken", "next"), ran)
		assertEquals(listOf(null, "next"), delivered)
	}

	@Test
	fun `a task that decodes nothing delivers null`() {
		submit("empty") { null }

		runBackground()

		assertNull(delivered.single())
	}

	@Test
	fun `the queue starts again after it ran empty`() {
		submit("a")
		runBackground()
		submit("b")

		assertEquals(1, background.size)
		runBackground()

		assertEquals(listOf("a", "b"), ran)
		assertFalse(released.contains("a"))
	}
}
