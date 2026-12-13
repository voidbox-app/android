package org.cryptomator.presentation.util

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test

class WhileUnlockedTest {

	private val memory = mutableMapOf<String, String>()

	private fun put(vault: Iterator<Boolean>): Boolean {
		return WhileUnlocked.put({ vault.next() }, { memory["1/a"] = "bitmap" }, { memory.remove("1/a") })
	}

	@Test
	fun testPutWhileUnlockedStands() {
		assertThat(put(listOf(true, true).iterator()), `is`(true))
		assertThat(memory["1/a"], `is`("bitmap"))
	}

	@Test
	fun testNothingPutOnceLocked() {
		var puts = 0
		val result = WhileUnlocked.put({ false }, { puts++ }, { })
		assertThat(result, `is`(false))
		assertThat(puts, `is`(0))
	}

	@Test
	fun testPutRacingTheLockIsTakenBack() {
		assertThat(put(listOf(true, false).iterator()), `is`(false))
		assertThat(memory.containsKey("1/a"), `is`(false))
	}

	@Test
	fun testChecksBeforeAndAfterThePut() {
		val order = mutableListOf<String>()
		WhileUnlocked.put({ order.add("check"); true }, { order.add("put") }, { order.add("remove") })
		assertThat(order, `is`(listOf("check", "put", "check")))
	}
}
