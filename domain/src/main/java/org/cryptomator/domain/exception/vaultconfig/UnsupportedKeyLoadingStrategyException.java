package org.cryptomator.domain.exception.vaultconfig;

import org.cryptomator.domain.exception.FatalBackendException;

public class UnsupportedKeyLoadingStrategyException extends FatalBackendException {

	public UnsupportedKeyLoadingStrategyException() {
		super("The vault config asks for an unsupported key loading strategy");
	}

}
