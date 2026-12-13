package org.cryptomator.presentation.util

import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.CoreMatchers.nullValue
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class FolderLocationTest {

	@ParameterizedTest
	@ValueSource(strings = ["", "/", "//"])
	fun testVaultRoot(path: String) {
		assertThat(FolderLocation.title(path, VAULT), `is`(VAULT))
		assertThat(FolderLocation.pathAbove(path, VAULT), `is`(nullValue()))
		assertThat(FolderLocation.partsAbove(path, VAULT), `is`(emptyList()))
		assertThat(FolderLocation.parentName(path, VAULT), `is`(nullValue()))
	}

	@ParameterizedTest
	@CsvSource(
		"/Photos, Photos, Personal",
		"/Photos/2026, 2026, Personal › Photos",
		"Photos/2026/, 2026, Personal › Photos",
		"/Photos/2026/Trips, Trips, Personal › Photos › 2026"
	)
	fun testTitleAndPathAboveBelowTheRoot(path: String, expectedTitle: String, expectedPathAbove: String) {
		assertThat(FolderLocation.title(path, VAULT), `is`(expectedTitle))
		assertThat(FolderLocation.pathAbove(path, VAULT), `is`(expectedPathAbove))
		assertThat(FolderLocation.partsAbove(path, VAULT).joinToString(FolderLocation.SEPARATOR), `is`(expectedPathAbove))
	}

	@ParameterizedTest
	@CsvSource(
		"/Photos, Personal",
		"/Photos/2026, Photos",
		"/Photos/2026/Trips, 2026"
	)
	fun testParentNameIsTheVaultOneLevelBelowTheRoot(path: String, expectedParent: String) {
		assertThat(FolderLocation.parentName(path, VAULT), `is`(expectedParent))
	}

	@Test
	fun testParentStepAtTheVaultRootIsNone() {
		// the root has no parent and nothing on the back stack, in the move chooser and in the others
		assertThat(FolderLocation.parentStep(0, true) { false }, `is`(FolderLocation.ParentStep.NONE))
		assertThat(FolderLocation.parentStep(0, false) { false }, `is`(FolderLocation.ParentStep.NONE))
	}

	@ParameterizedTest
	@ValueSource(booleans = [true, false])
	fun testParentStepPopsTheBackStackWhenItHasEntries(isMoveChooser: Boolean) {
		assertThat(FolderLocation.parentStep(2, isMoveChooser) { true }, `is`(FolderLocation.ParentStep.POP_BACK_STACK))
	}

	@Test
	fun testParentStepOpensTheParentInTheMoveChooserWithoutBackStack() {
		assertThat(FolderLocation.parentStep(0, true) { true }, `is`(FolderLocation.ParentStep.OPEN_PARENT))
	}

	@Test
	fun testParentStepIsNoneInOtherChoosersWithoutBackStack() {
		assertThat(FolderLocation.parentStep(0, false) { true }, `is`(FolderLocation.ParentStep.NONE))
	}

	@Test
	fun testParentStepDoesNotAskForTheParentWhenTheBackStackDecides() {
		assertThat(FolderLocation.parentStep(1, true) { throw AssertionError("parent asked") }, `is`(FolderLocation.ParentStep.POP_BACK_STACK))
		assertThat(FolderLocation.parentStep(0, false) { throw AssertionError("parent asked") }, `is`(FolderLocation.ParentStep.NONE))
	}

	companion object {

		private const val VAULT = "Personal"
	}
}
