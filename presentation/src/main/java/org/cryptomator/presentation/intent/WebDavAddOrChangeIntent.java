package org.cryptomator.presentation.intent;

import org.cryptomator.generator.Intent;
import org.cryptomator.generator.Optional;
import org.cryptomator.presentation.connection.webdav.WebDavAddOrChangeActivity;
import org.cryptomator.presentation.model.WebDavCloudModel;

@Intent(WebDavAddOrChangeActivity.class)
public interface WebDavAddOrChangeIntent {

	@Optional
	WebDavCloudModel webDavCloud();
}
