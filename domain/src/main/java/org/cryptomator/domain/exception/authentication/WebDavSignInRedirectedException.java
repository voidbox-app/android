package org.cryptomator.domain.exception.authentication;

import org.cryptomator.domain.Cloud;

public class WebDavSignInRedirectedException extends AuthenticationException {

	private final String redirectOrigin;

	public WebDavSignInRedirectedException(Cloud cloud, String redirectOrigin) {
		super(cloud);
		this.redirectOrigin = redirectOrigin;
	}

	/**
	 * Scheme, host and a non-default port of the address the sign-in was redirected to. Kept out of the message, so that
	 * it does not appear where the exception is logged.
	 */
	public String getRedirectOrigin() {
		return redirectOrigin;
	}
}
