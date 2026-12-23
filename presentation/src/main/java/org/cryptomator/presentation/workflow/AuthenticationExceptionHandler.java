package org.cryptomator.presentation.workflow;

import android.content.Intent;

import org.cryptomator.domain.exception.authentication.AuthenticationException;
import org.cryptomator.generator.BoundCallback;
import org.cryptomator.presentation.intent.AuthenticateCloudIntentBuilder;
import org.cryptomator.presentation.model.mappers.CloudModelMapper;
import org.cryptomator.presentation.presenter.ContextHolder;
import org.cryptomator.presentation.presenter.Presenter;

import javax.inject.Inject;

import static org.cryptomator.presentation.intent.Intents.authenticateCloudIntent;

public class AuthenticationExceptionHandler {

	private final CloudModelMapper cloudModelMapper;

	@Inject
	public AuthenticationExceptionHandler(CloudModelMapper cloudModelMapper) {
		this.cloudModelMapper = cloudModelMapper;
	}

	public boolean handleAuthenticationException(Presenter<?> presenter, Throwable e, BoundCallback callback) {
		return handle(presenter, e, callback, false);
	}

	public boolean handleAuthenticationExceptionOfUnsavedConnection(Presenter<?> presenter, Throwable e, BoundCallback callback) {
		return handle(presenter, e, callback, true);
	}

	private boolean handle(Presenter<?> presenter, Throwable e, BoundCallback callback, boolean unsavedConnection) {
		if (e instanceof AuthenticationException) {
			presenter.requestActivityResult( //
					callback, //
					signInIntent(presenter, (AuthenticationException) e, unsavedConnection));
			return true;
		} else {
			return false;
		}
	}

	public Intent signInIntentOfUnsavedConnection(ContextHolder contextHolder, AuthenticationException e) {
		return signInIntent(contextHolder, e, true);
	}

	private Intent signInIntent(ContextHolder contextHolder, AuthenticationException e, boolean unsavedConnection) {
		AuthenticateCloudIntentBuilder intentBuilder = authenticateCloudIntent() //
				.withCloud(cloudModelMapper.toModel(e.getCloud())) //
				.withError(e) //
				.withUnsavedConnection(unsavedConnection);
		if (e.getRecoveryAction().isPresent()) {
			intentBuilder = intentBuilder.withRecoveryAction(e.getRecoveryAction().get());
		}
		return intentBuilder.build(contextHolder);
	}

}
