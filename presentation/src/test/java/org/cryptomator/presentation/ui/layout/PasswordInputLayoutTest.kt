package org.cryptomator.presentation.ui.layout

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class PasswordInputLayoutTest {

	@Test
	fun testEveryPasswordFieldOfTheLayoutsIsAPasswordEditTextDirectlyInsideIt() {
		val passwordFields = layoutFiles().flatMap { file -> passwordFields(file).map { file.name to it } }
		assertFalse(passwordFields.isEmpty())

		val unprotected = passwordFields //
			.filterNot { (_, field) -> isProtected(field) } //
			.map { (fileName, field) -> "$fileName ${field.getAttribute("android:id")}" }

		assertEquals(emptyList<String>(), unprotected)
	}

	private fun isProtected(field: Element) =
		field.nodeName == PasswordEditText::class.java.name && field.parentNode.nodeName == PasswordInputLayout::class.java.name

	private fun layoutFiles() = File("../presentation/src").walk() //
		.filter { it.extension == "xml" && it.parentFile.name.startsWith("layout") }.toList()

	private fun passwordFields(layoutFile: File): List<Element> {
		val elements = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(layoutFile).getElementsByTagName("*")
		return (0 until elements.length).map { elements.item(it) as Element } //
			.filter { it.getAttribute("android:inputType").split("|").any(HIDDEN_INPUT_TYPES::contains) }
	}

	private companion object {

		val HIDDEN_INPUT_TYPES = setOf("textPassword", "textWebPassword", "numberPassword")
	}
}
