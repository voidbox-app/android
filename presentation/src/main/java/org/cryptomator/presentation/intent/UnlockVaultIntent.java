package org.cryptomator.presentation.intent;

import org.cryptomator.domain.UnverifiedVaultConfig;
import org.cryptomator.generator.Intent;
import org.cryptomator.generator.Optional;
import org.cryptomator.presentation.model.VaultModel;
import org.cryptomator.presentation.ui.activity.UnlockVaultActivity;

@Intent(UnlockVaultActivity.class)
public interface UnlockVaultIntent {

	VaultModel vaultModel();

	VaultAction vaultAction();

	/** Null also for a vault without a configuration file. */
	@Optional
	UnverifiedVaultConfig unverifiedVaultConfig();

	enum VaultAction {
		UNLOCK, UNLOCK_FOR_BIOMETRIC_AUTH, ENCRYPT_PASSWORD, CHANGE_PASSWORD
	}

}
