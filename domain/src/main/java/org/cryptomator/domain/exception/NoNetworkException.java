package org.cryptomator.domain.exception;

public class NoNetworkException extends NetworkConnectionException {

	public NoNetworkException() {
	}

	public NoNetworkException(Throwable cause) {
		super(cause);
	}
}
