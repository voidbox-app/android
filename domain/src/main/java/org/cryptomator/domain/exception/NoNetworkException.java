package org.cryptomator.domain.exception;

/**
 * The device has no network: found before a request was sent, or when a request failed.
 *
 * The cause, if any, is how the request failed.
 */
public class NoNetworkException extends NetworkConnectionException {

	public NoNetworkException() {
	}

	public NoNetworkException(Throwable cause) {
		super(cause);
	}
}
