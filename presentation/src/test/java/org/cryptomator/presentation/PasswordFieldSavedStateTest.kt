package org.cryptomator.presentation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Android stores saved state outside the app, so no password field may save itself. See "Data protection" in CONVENTIONS.md. */
class PasswordFieldSavedStateTest {

	/** Layouts of screens that have no ViewModel yet. This list only shrinks: no layout is added here. */
	private val notMovedYet = setOf(
		"dialog_change_password.xml",
		"dialog_enter_password.xml",
		"fragment_set_password.xml",
		"fragment_setup_s3.xml",
	)

	private val unprotectedFields: Map<String, List<String>> = File("src/main/res").listFiles { folder -> folder.name.startsWith("layout") }!!
		.flatMap { it.listFiles()!!.toList() }
		.groupBy({ it.name }, ::unprotectedPasswordFields)
		.mapValues { (_, fields) -> fields.flatten() }
		.filterValues { it.isNotEmpty() }

	@Test
	fun `password fields do not save themselves`() {
		assertEquals(
			emptyMap<String, List<String>>(),
			unprotectedFields - notMovedYet,
			"Add android:saveEnabled=\"false\" to these fields and keep their snapshot in the ViewModel, as WebDavAddOrChangeFragment does"
		)
	}

	@Test
	fun `the list of layouts not moved yet is up to date`() {
		assertEquals(
			emptySet<String>(),
			notMovedYet - unprotectedFields.keys,
			"These layouts have no unprotected password field any more: remove them from notMovedYet"
		)
	}

	private fun unprotectedPasswordFields(layout: File): List<String> {
		val elements = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(layout).getElementsByTagName("*")
		return (0 until elements.length).map { elements.item(it) as Element }
			.filter { "Password" in it.getAttribute("android:inputType") && it.getAttribute("android:saveEnabled") != "false" }
			.map { it.getAttribute("android:id").ifEmpty { "a field without id" } }
	}
}
