package org.cryptomator.presentation.exception

import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.authentication.WebDavSignInRedirectedException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.cryptomator.presentation.R
import org.cryptomator.presentation.ui.activity.view.View
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

class SignInRedirectedExceptionHandlerTest {

	private val cloud = WebDavCloud.aWebDavCloudCloud().withId(1L).withUrl("https://dav.example.com").withUsername("anna").withPassword("encrypted").build()
	private val error = WebDavSignInRedirectedException(cloud, "https://www.example.com")
	private val view = mock<View>()
	private val inTest = SignInRedirectedExceptionHandler()

	@Test
	fun testTheShortMessageIsShown() {
		assertTrue(inTest.handle(view, error))

		verify(view).showError(R.string.error_sign_in_redirected_short)
	}

	@Test
	fun testAWrappedExceptionShowsTheShortMessage() {
		assertTrue(inTest.handle(view, FatalBackendException(error)))

		verify(view).showError(R.string.error_sign_in_redirected_short)
	}

	@Test
	fun testACancelledOperationIsLeftToTheCancellationHandler() {
		assertFalse(inTest.handle(view, CancellationException(error)))

		verify(view, never()).showError(any<Int>())
	}

	@Test
	fun testOtherErrorsAreLeftToTheOtherHandlers() {
		assertFalse(inTest.handle(view, WrongCredentialsException(cloud)))

		verify(view, never()).showError(any<Int>())
	}
}
