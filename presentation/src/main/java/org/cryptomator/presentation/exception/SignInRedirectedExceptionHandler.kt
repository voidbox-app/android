package org.cryptomator.presentation.exception

import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.authentication.WebDavSignInRedirectedException
import org.cryptomator.presentation.R
import org.cryptomator.presentation.ui.activity.view.View
import org.cryptomator.util.ExceptionUtil

/**
 * Also when the exception arrives wrapped. A cancelled operation stays silent even if it failed this way: the
 * cancellation handler comes later in the list. The message does not contain the address.
 */
internal class SignInRedirectedExceptionHandler : ExceptionHandler() {

	override fun supports(e: Throwable): Boolean {
		return ExceptionUtil.contains(e, WebDavSignInRedirectedException::class.java) && !ExceptionUtil.contains(e, CancellationException::class.java)
	}

	override fun doHandle(view: View, e: Throwable) {
		view.showError(R.string.error_sign_in_redirected_short)
	}
}
