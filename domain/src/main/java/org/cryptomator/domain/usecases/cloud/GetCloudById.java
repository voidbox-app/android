package org.cryptomator.domain.usecases.cloud;

import org.cryptomator.domain.Cloud;
import org.cryptomator.domain.exception.BackendException;
import org.cryptomator.domain.repository.CloudRepository;
import org.cryptomator.generator.Parameter;
import org.cryptomator.generator.UseCase;

@UseCase
class GetCloudById {

	private final CloudRepository cloudRepository;
	private final Long id;

	public GetCloudById(CloudRepository cloudRepository, @Parameter Long id) {
		this.cloudRepository = cloudRepository;
		this.id = id;
	}

	public Cloud execute() throws BackendException {
		return cloudRepository.load(id);
	}
}
