package org.cryptomator.domain.usecases.cloud;

import org.cryptomator.domain.WebDavCloud;
import org.cryptomator.domain.repository.CloudRepository;
import org.cryptomator.generator.Parameter;
import org.cryptomator.generator.UseCase;

@UseCase
class UseCloudConnectionForThisSession {

	private final WebDavCloud cloud;
	private final CloudRepository cloudRepository;

	public UseCloudConnectionForThisSession(CloudRepository cloudRepository, @Parameter WebDavCloud cloud) {
		this.cloud = cloud;
		this.cloudRepository = cloudRepository;
	}

	public Boolean execute() {
		return cloudRepository.useForThisSession(cloud);
	}
}
