package org.cryptomator.domain.exception;

/**
 * The server answered a request with an HTTP status that says it didn't carry it out.
 */
public class ServerRefusedException extends FatalBackendException {

	private final int statusCode;

	public ServerRefusedException(int statusCode) {
		super("Response code isn't between 200 and 300: " + statusCode);
		this.statusCode = statusCode;
	}

	public ServerRefusedException(int statusCode, Throwable cause) {
		super("Response code isn't between 200 and 300: " + statusCode, cause);
		this.statusCode = statusCode;
	}

	public int getStatusCode() {
		return statusCode;
	}
}
