package org.cryptomator.presentation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

class SignInRedirectedStringsTest {

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = ["values", "values-ru-rRU", "values-uk-rUA"])
	fun testOnlyTheFormMessageHasAnAddressPlaceholder(folder: String) {
		val strings = strings(folder)

		assertEquals(listOf("%1\$s"), PLACEHOLDER.findAll(strings.getValue("error_sign_in_redirected")).map { it.value }.toList())
		// a word joiner keeps the full stop on the line of the address
		assertTrue(strings.getValue("error_sign_in_redirected").contains("%1\$s\\u2060."))
		assertEquals(0, PLACEHOLDER.findAll(strings.getValue("error_sign_in_redirected_short")).count())
		assertEquals(0, PLACEHOLDER.findAll(strings.getValue("error_sign_in_redirected_copy_address")).count())
		assertEquals(0, PLACEHOLDER.findAll(strings.getValue("error_sign_in_redirected_address_copied")).count())
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource(
		delimiter = '|',
		value = [
			"values|The connection is not encrypted. The password is sent as plain text.",
			"values-ru-rRU|Соединение не защищено. Пароль передаётся открытым текстом.",
			"values-uk-rUA|З\u2019єднання не захищене. Пароль передається відкритим текстом.",
		]
	)
	fun testTheHttpWarningOfTheWebDavFormIsVerbatimWithoutPlaceholder(folder: String, text: String) {
		val warning = strings(folder).getValue("screen_webdav_settings_msg_http_not_encrypted")

		assertEquals(text, warning)
		assertEquals(0, PLACEHOLDER.findAll(warning).count())
	}

	private fun strings(folder: String): Map<String, String> {
		val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml"))
		val nodes = document.getElementsByTagName("string")
		return (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
	}

	companion object {

		private val PLACEHOLDER = Regex("%(\\d+\\$)?[a-zA-Z]")
	}
}
