package org.cryptomator.domain.usecases;

/**
 * Tells one run of a use case that its result is no longer wanted.
 */
public interface CancelSignal {

	boolean isCancelled();

	/**
	 * @param action run once when the signal is cancelled, or at once if it already is
	 */
	void onCancel(Runnable action);

}
