package org.cryptomator.data.repository

import org.cryptomator.data.cloud.CloudContentRepositoryFactories
import org.cryptomator.data.cloud.crypto.CryptoCloudContentRepositoryFactory
import org.cryptomator.data.cloud.crypto.CryptoCloudFactory
import org.cryptomator.data.db.dao.CloudDao
import org.cryptomator.data.db.mappers.CloudEntityMapper
import org.cryptomator.data.util.NetworkConnectionCheck
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.exception.NotFoundException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class CloudRepositoryImplTest {

	private val dispatchingCloudContentRepository = DispatchingCloudContentRepository(mock<CloudContentRepositoryFactories>(), mock<NetworkConnectionCheck>(), mock<CryptoCloudContentRepositoryFactory>())
	private val cloudDao = mock<CloudDao>()
	private val inTest = CloudRepositoryImpl(CloudEntityMapper(), mock<CryptoCloudFactory>(), cloudDao, dispatchingCloudContentRepository)

	private val cloud = WebDavCloud.aWebDavCloudCloud() //
		.withId(3L) //
		.withUrl("https://cloud.example.org/remote.php/webdav") //
		.withUsername("alice") //
		.withPassword("password") //
		.withCertificate("-----BEGIN CERTIFICATE-----\nAAAA-----END CERTIFICATE-----") //
		.build()

	@Test
	fun testConnectionIsReadById() {
		whenever(cloudDao.load(3L)).thenReturn(CloudEntityMapper().toEntity(cloud))

		val loaded = inTest.load(3L) as WebDavCloud

		assertEquals(listOf(cloud.id(), cloud.url(), cloud.password()), listOf(loaded.id(), loaded.url(), loaded.password()))
		assertThrows(NotFoundException::class.java) { inTest.load(4L) }
	}

	@Test
	fun testStoredConnectionIsUsedForThisSession() {
		assertTrue(inTest.useForThisSession(cloud))
	}

	@Test
	fun testConnectionWithoutAnIdIsRefused() {
		val unsaved = WebDavCloud.aCopyOf(cloud).withId(null).build()

		assertThrows(IllegalArgumentException::class.java) { inTest.useForThisSession(unsaved) }
	}

	@Test
	fun testDeletedConnectionIsNotUsedForThisSession() {
		inTest.delete(cloud)

		assertFalse(inTest.useForThisSession(cloud))
	}
}
