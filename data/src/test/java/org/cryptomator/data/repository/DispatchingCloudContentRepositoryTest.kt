package org.cryptomator.data.repository

import org.cryptomator.data.cloud.CloudContentRepositoryFactories
import org.cryptomator.data.cloud.crypto.CryptoCloud
import org.cryptomator.data.cloud.crypto.CryptoCloudContentRepositoryFactory
import org.cryptomator.data.util.NetworkConnectionCheck
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.CloudNode
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.DropboxCloud
import org.cryptomator.domain.LocalStorageCloud
import org.cryptomator.domain.S3Cloud
import org.cryptomator.domain.Vault
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.CloudNodeAlreadyExistsException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.NoNetworkException
import org.cryptomator.domain.exception.NoSuchBucketException
import org.cryptomator.domain.exception.NotFoundException
import org.cryptomator.domain.exception.ServerRefusedException
import org.cryptomator.domain.exception.authentication.NoAuthenticationProvidedException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.cryptomator.domain.repository.CloudContentRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.same
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException

class DispatchingCloudContentRepositoryTest {

	private val factory = mock<CloudContentRepositoryFactory>()
	private val factories = mock<CloudContentRepositoryFactories>()
	private val repositoryOfUsedCloud = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()
	private val repositoryOfStoredCloud = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()

	private val usedCloud = webDavCloud("oldPassword")
	private val storedCloud = webDavCloud("newPassword")

	private val cryptoCloudContentRepositoryFactory = mock<CryptoCloudContentRepositoryFactory>()
	private val networkConnectionCheck = mock<NetworkConnectionCheck>()

	private lateinit var inTest: DispatchingCloudContentRepository

	@BeforeEach
	fun setup() {
		whenever(factories.iterator()).thenAnswer { listOf(factory).iterator() }
		whenever(factory.supports(any())).thenReturn(true)
		whenever(factory.cloudContentRepositoryFor(any())).thenReturn(repositoryOfUsedCloud)
		whenever(factory.cloudContentRepositoryFor(same(storedCloud))).thenReturn(repositoryOfStoredCloud)
		inTest = DispatchingCloudContentRepository(factories, networkConnectionCheck, cryptoCloudContentRepositoryFactory)
	}

	@Test
	fun testStoredCloudReplacesTheRepositoryOfAUsedCloud() {
		inTest.root(usedCloud)

		inTest.updateCloudContentRepositoryFor(storedCloud)
		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfStoredCloud).resolve(usedCloud, "/vault")
		verify(repositoryOfUsedCloud, never()).resolve(any(), any())
	}

	@Test
	fun testStoredCloudWithoutARepositoryCreatesNone() {
		inTest.updateCloudContentRepositoryFor(storedCloud)

		verify(factory, never()).cloudContentRepositoryFor(any())
	}

	@Test
	fun testStoredCloudWithoutARepositoryIsUsedByARequestCarryingTheOldCloud() {
		inTest.updateCloudContentRepositoryFor(storedCloud)
		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfStoredCloud).resolve(usedCloud, "/vault")
		verify(factory, never()).cloudContentRepositoryFor(same(usedCloud))
	}

	@Test
	fun testWriteThatFailsToReachTheServerWhenTheNetworkIsGoneFailsForTheMissingNetwork() {
		val failure = FatalBackendException(ConnectException("Failed to connect"))
		failingWrite(failure)
		whenever(networkConnectionCheck.isPresent).thenReturn(false)

		val thrown = assertThrows(NoNetworkException::class.java) { write() }

		assertSame(failure, thrown.cause)
	}

	@Test
	fun testWriteThatFailsToReachTheServerWhileTheNetworkIsPresentKeepsItsFailure() {
		val failure = FatalBackendException(ConnectException("Failed to connect"))
		failingWrite(failure)
		whenever(networkConnectionCheck.isPresent).thenReturn(true)

		val thrown = assertThrows(FatalBackendException::class.java) { write() }

		assertSame(failure, thrown)
	}

	@ParameterizedTest
	@MethodSource("failuresThatKeepTheirOwnReason")
	fun testWriteFailureWithItsOwnReasonIsKeptWhenTheNetworkIsGone(failure: Exception) {
		failingWrite(failure)
		whenever(networkConnectionCheck.isPresent).thenReturn(false)

		val thrown = assertThrows(Exception::class.java) { write() }

		assertSame(failure, thrown)
	}

	@Test
	fun testWriteWithAFailedSignInRemovesTheRepositoryWhenTheNetworkIsGone() {
		failingWrite(WrongCredentialsException(usedCloud).apply { initCause(IOException()) })
		whenever(networkConnectionCheck.isPresent).thenReturn(false)

		assertThrows(WrongCredentialsException::class.java) { write() }
		inTest.resolve(usedCloud, "/vault")

		verify(factory, times(2)).cloudContentRepositoryFor(same(usedCloud))
	}

	@Test
	fun testStoredCloudIsUsedAgainAfterAnAuthenticationErrorRemovedItsRepository() {
		val rebuiltRepositoryOfStoredCloud = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()
		whenever(factory.cloudContentRepositoryFor(same(storedCloud))).thenReturn(repositoryOfStoredCloud, rebuiltRepositoryOfStoredCloud)
		whenever(repositoryOfStoredCloud.root(usedCloud)).thenThrow(WrongCredentialsException(storedCloud))
		inTest.root(usedCloud)
		inTest.updateCloudContentRepositoryFor(storedCloud)

		assertThrows(WrongCredentialsException::class.java) { inTest.root(usedCloud) }
		inTest.resolve(usedCloud, "/vault")

		verify(rebuiltRepositoryOfStoredCloud).resolve(usedCloud, "/vault")
		verify(factory, times(1)).cloudContentRepositoryFor(same(usedCloud))
		verify(factory, times(2)).cloudContentRepositoryFor(same(storedCloud))
	}

	@Test
	fun testVaultReachesTheRepositoryOfTheStoredCloud() {
		val vault = Vault.aVault().withId(1L).withName("vault").withPath("/vault").withCloud(usedCloud).withPosition(1).build()
		val cryptoCloud = mock<CryptoCloud>()
		whenever(cryptoCloud.type()).thenReturn(CloudType.CRYPTO)
		whenever(cryptoCloud.vault).thenReturn(vault)
		val repositoryOfVault = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()
		whenever(factory.cloudContentRepositoryFor(same(cryptoCloud))).thenReturn(repositoryOfVault)
		// the vault's nodes carry the cloud the vault was unlocked with
		whenever(repositoryOfVault.root(cryptoCloud)).thenAnswer { inTest.resolve(vault.cloud, vault.path) }
		val nodeOfVault = mock<CloudNode>()
		whenever(nodeOfVault.cloud).thenReturn(usedCloud)
		whenever(repositoryOfUsedCloud.exists(nodeOfVault)).thenThrow(WrongCredentialsException(usedCloud))
		inTest.root(cryptoCloud)
		assertThrows(WrongCredentialsException::class.java) { inTest.exists(nodeOfVault) }

		inTest.updateCloudContentRepositoryFor(storedCloud)
		inTest.root(cryptoCloud)

		verify(cryptoCloudContentRepositoryFactory).updateCloudInCryptor(vault, storedCloud)
		verify(repositoryOfUsedCloud, times(1)).resolve(usedCloud, "/vault")
		verify(repositoryOfStoredCloud, times(1)).resolve(usedCloud, "/vault")
		verify(factory, times(1)).cloudContentRepositoryFor(same(cryptoCloud))
	}

	@Test
	fun testVaultUnlockedAgainAfterASaveReachesTheRepositoryOfTheStoredCloud() {
		val vault = vaultOn(usedCloud)
		val cryptoCloud = cryptoCloudOf(vault)
		inTest.root(cryptoCloud)
		inTest.updateCloudContentRepositoryFor(storedCloud)

		inTest.removeCloudContentRepositoryFor(cryptoCloud)
		val unlockedAgain = cryptoCloudOf(vault)
		inTest.root(unlockedAgain)

		verify(repositoryOfUsedCloud, times(1)).resolve(usedCloud, "/vault")
		verify(repositoryOfStoredCloud, times(1)).resolve(usedCloud, "/vault")
	}

	@Test
	fun testCertificateAcceptedForThisSessionAfterASaveIsUsed() {
		val sessionCloud = webDavCloudWithCertificate(storedCloud)
		val repositoryOfSessionCloud = repositoryFor(sessionCloud)
		inTest.updateCloudContentRepositoryFor(storedCloud)
		inTest.root(usedCloud)

		inTest.useCloudForThisSession(sessionCloud)
		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfSessionCloud).resolve(usedCloud, "/vault")
		verify(repositoryOfStoredCloud, never()).resolve(any(), any())
	}

	@Test
	fun testSaveAfterACertificateAcceptedForThisSessionWins() {
		val sessionCloud = webDavCloudWithCertificate(usedCloud)
		val repositoryOfSessionCloud = repositoryFor(sessionCloud)
		inTest.useCloudForThisSession(sessionCloud)
		inTest.root(usedCloud)

		inTest.updateCloudContentRepositoryFor(storedCloud)
		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfSessionCloud).root(usedCloud)
		verify(repositoryOfStoredCloud).resolve(usedCloud, "/vault")
		verify(repositoryOfSessionCloud, never()).resolve(any(), any())
	}

	@Test
	fun testCertificateAcceptedForThisSessionIsUsedAgainAfterAnAuthenticationError() {
		val sessionCloud = webDavCloudWithCertificate(usedCloud)
		val repositoryOfSessionCloud = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()
		val rebuiltRepositoryOfSessionCloud = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()
		whenever(factory.cloudContentRepositoryFor(same(sessionCloud))).thenReturn(repositoryOfSessionCloud, rebuiltRepositoryOfSessionCloud)
		whenever(repositoryOfSessionCloud.root(usedCloud)).thenThrow(WrongCredentialsException(sessionCloud))
		inTest.useCloudForThisSession(sessionCloud)

		assertThrows(WrongCredentialsException::class.java) { inTest.root(usedCloud) }
		inTest.resolve(usedCloud, "/vault")

		verify(rebuiltRepositoryOfSessionCloud).resolve(usedCloud, "/vault")
		verify(factory, never()).cloudContentRepositoryFor(same(usedCloud))
	}

	@Test
	fun testCertificateAcceptedForThisSessionIsUsedAfterTheVaultIsLockedAndUnlocked() {
		val sessionCloud = webDavCloudWithCertificate(usedCloud)
		val repositoryOfSessionCloud = repositoryFor(sessionCloud)
		val vault = vaultOn(usedCloud)
		val cryptoCloud = cryptoCloudOf(vault)
		inTest.useCloudForThisSession(sessionCloud)
		inTest.root(cryptoCloud)

		inTest.removeCloudContentRepositoryFor(cryptoCloud)
		inTest.root(cryptoCloudOf(vault))

		verify(repositoryOfSessionCloud, times(2)).resolve(usedCloud, "/vault")
		verify(factory, never()).cloudContentRepositoryFor(same(usedCloud))
	}

	@Test
	fun testSessionUseAfterASaveWithOtherSettingsIsIgnored() {
		val sessionCloud = webDavCloudWithCertificate(usedCloud)
		val repositoryOfSessionCloud = repositoryFor(sessionCloud)
		inTest.updateCloudContentRepositoryFor(storedCloud)

		val used = inTest.useCloudForThisSession(sessionCloud)
		inTest.resolve(usedCloud, "/vault")

		assertFalse(used)
		verify(repositoryOfStoredCloud).resolve(usedCloud, "/vault")
		verify(factory, never()).cloudContentRepositoryFor(same(sessionCloud))
		verify(repositoryOfSessionCloud, never()).resolve(any(), any())
	}

	@Test
	fun testSessionUseOverASavedCertificateIsIgnored() {
		val savedWithCertificate = webDavCloudWithCertificate(storedCloud)
		val repositoryOfSavedCloud = repositoryFor(savedWithCertificate)
		val sessionCloud = WebDavCloud.aCopyOf(storedCloud).withCertificate("another certificate").build()
		inTest.updateCloudContentRepositoryFor(savedWithCertificate)

		val used = inTest.useCloudForThisSession(sessionCloud)
		inTest.resolve(usedCloud, "/vault")

		assertFalse(used)
		verify(repositoryOfSavedCloud).resolve(usedCloud, "/vault")
		verify(factory, never()).cloudContentRepositoryFor(same(sessionCloud))
	}

	@Test
	fun testSecondSessionUseReplacesTheFirst() {
		val firstSessionCloud = webDavCloudWithCertificate(usedCloud, "first")
		val secondSessionCloud = webDavCloudWithCertificate(usedCloud, "second")
		val repositoryOfFirstSessionCloud = repositoryFor(firstSessionCloud)
		val repositoryOfSecondSessionCloud = repositoryFor(secondSessionCloud)
		assertTrue(inTest.useCloudForThisSession(firstSessionCloud))
		inTest.resolve(usedCloud, "/vault")

		val used = inTest.useCloudForThisSession(secondSessionCloud)
		inTest.resolve(usedCloud, "/vault")

		assertTrue(used)
		verify(repositoryOfFirstSessionCloud, times(1)).resolve(usedCloud, "/vault")
		verify(repositoryOfSecondSessionCloud, times(1)).resolve(usedCloud, "/vault")
	}

	@Test
	fun testSaveAfterTwoSessionUsesWins() {
		val savedWithCertificate = webDavCloudWithCertificate(storedCloud, "saved")
		val repositoryOfSavedCloud = repositoryFor(savedWithCertificate)
		assertTrue(inTest.useCloudForThisSession(webDavCloudWithCertificate(usedCloud, "first")))
		assertTrue(inTest.useCloudForThisSession(webDavCloudWithCertificate(usedCloud, "second")))

		inTest.updateCloudContentRepositoryFor(savedWithCertificate)
		val usedAfterTheSave = inTest.useCloudForThisSession(webDavCloudWithCertificate(storedCloud, "third"))
		inTest.resolve(usedCloud, "/vault")

		assertFalse(usedAfterTheSave)
		verify(repositoryOfSavedCloud).resolve(usedCloud, "/vault")
	}

	@Test
	fun testSessionUseAfterASaveWithAnotherUrlIsIgnored() {
		val savedWithAnotherUrl = WebDavCloud.aCopyOf(usedCloud).withUrl("https://other.example.org/webdav").build()
		inTest.updateCloudContentRepositoryFor(savedWithAnotherUrl)

		assertFalse(inTest.useCloudForThisSession(webDavCloudWithCertificate(usedCloud)))
	}

	@Test
	fun testSessionUseAfterASaveWithAnotherUserNameIsIgnored() {
		val savedWithAnotherUserName = WebDavCloud.aCopyOf(usedCloud).withUsername("bob").build()
		inTest.updateCloudContentRepositoryFor(savedWithAnotherUserName)

		assertFalse(inTest.useCloudForThisSession(webDavCloudWithCertificate(usedCloud)))
	}

	@Test
	fun testRemovalEndsTheSessionUse() {
		assertTrue(inTest.useCloudForThisSession(webDavCloudWithCertificate(usedCloud)))

		inTest.removeCloudContentRepositoryFor(usedCloud)

		val connectionsUsedForThisSession = DispatchingCloudContentRepository::class.java.getDeclaredField("connectionsUsedForThisSession").apply { isAccessible = true }.get(inTest) as Set<*>
		assertTrue(connectionsUsedForThisSession.isEmpty())
	}

	@Test
	fun testSessionUseForARemovedConnectionIsIgnored() {
		val sessionCloud = webDavCloudWithCertificate(usedCloud)
		repositoryFor(sessionCloud)
		inTest.removeCloudContentRepositoryFor(usedCloud)

		val used = inTest.useCloudForThisSession(sessionCloud)
		inTest.resolve(usedCloud, "/vault")

		assertFalse(used)
		verify(repositoryOfUsedCloud).resolve(usedCloud, "/vault")
		verify(factory, never()).cloudContentRepositoryFor(same(sessionCloud))
	}

	@Test
	fun testConnectionCreatedAgainCanBeUsedForThisSession() {
		val sessionCloud = webDavCloudWithCertificate(storedCloud)
		val repositoryOfSessionCloud = repositoryFor(sessionCloud)
		inTest.removeCloudContentRepositoryFor(usedCloud)
		inTest.updateCloudContentRepositoryFor(storedCloud)

		val used = inTest.useCloudForThisSession(sessionCloud)
		inTest.resolve(usedCloud, "/vault")

		assertTrue(used)
		verify(repositoryOfSessionCloud).resolve(usedCloud, "/vault")
	}

	@Test
	fun testConnectionCreatedAgainWithANewIdIsBuiltFromItsOwnSettings() {
		val createdAgain = WebDavCloud.aCopyOf(storedCloud).withId(4L).build()
		val oldCopyOfCreatedAgain = WebDavCloud.aCopyOf(usedCloud).withId(4L).build()
		val repositoryOfCreatedAgain = repositoryFor(createdAgain)
		inTest.root(usedCloud)
		inTest.removeCloudContentRepositoryFor(usedCloud)

		inTest.updateCloudContentRepositoryFor(createdAgain)
		inTest.resolve(oldCopyOfCreatedAgain, "/vault")
		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfCreatedAgain).resolve(oldCopyOfCreatedAgain, "/vault")
		verify(repositoryOfCreatedAgain, never()).resolve(same(usedCloud), any())
		verify(factory, times(2)).cloudContentRepositoryFor(same(usedCloud))
	}

	@Test
	fun testRepositoryBuiltBeforeARemovalIsNotKept() {
		val builtBeforeTheRemoval = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()
		val builtAfterTheRemoval = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()
		val otherCloud = WebDavCloud.aCopyOf(usedCloud).withId(9L).build()
		var builds = 0
		whenever(factory.cloudContentRepositoryFor(same(usedCloud))).thenAnswer {
			builds++
			if (builds == 1) {
				// a vault is locked or a connection deleted while the repository is being built
				inTest.removeCloudContentRepositoryFor(otherCloud)
				builtBeforeTheRemoval
			} else {
				builtAfterTheRemoval
			}
		}

		inTest.resolve(usedCloud, "/vault")

		verify(builtAfterTheRemoval).resolve(usedCloud, "/vault")
		verify(builtBeforeTheRemoval, never()).resolve(any(), any())
	}

	@Test
	fun testSessionUseDuringABuildIsUsed() {
		val sessionCloud = webDavCloudWithCertificate(usedCloud)
		val repositoryOfSessionCloud = repositoryFor(sessionCloud)
		whenever(factory.cloudContentRepositoryFor(same(usedCloud))).thenAnswer {
			inTest.useCloudForThisSession(sessionCloud)
			repositoryOfUsedCloud
		}

		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfSessionCloud).resolve(usedCloud, "/vault")
		verify(repositoryOfUsedCloud, never()).resolve(any(), any())
	}

	@Test
	fun testCryptorsOfARemovedCloudAreDeregisteredOutsideTheLock() {
		val vault = vaultOn(usedCloud)
		inTest.root(cryptoCloudOf(vault))
		val lock = DispatchingCloudContentRepository::class.java.getDeclaredField("delegates").apply { isAccessible = true }.get(inTest)
		var lockHeld: Boolean? = null
		whenever(cryptoCloudContentRepositoryFactory.deregisterCryptor(any(), any())).thenAnswer {
			lockHeld = Thread.holdsLock(lock)
			null
		}

		inTest.removeCloudContentRepositoryFor(usedCloud)

		verify(cryptoCloudContentRepositoryFactory).deregisterCryptor(vault, false)
		assertEquals(false, lockHeld)
	}

	@Test
	fun testLaterSaveReplacesTheRememberedObject() {
		inTest.updateCloudContentRepositoryFor(usedCloud)
		inTest.updateCloudContentRepositoryFor(storedCloud)

		val cloudsInUse = DispatchingCloudContentRepository::class.java.getDeclaredField("cloudsInUse").apply { isAccessible = true }.get(inTest) as Map<*, *>
		assertSame(storedCloud, cloudsInUse.keys.single())
		assertSame(storedCloud, cloudsInUse.values.single())
	}

	@Test
	fun testLoggedOutCloudIsUsedWhenStoredAfterTheLogout() {
		val signedIn = DropboxCloud.aDropboxCloud().withId(7L).withAccessToken("token").withUsername("alice").build()
		val signedOut = DropboxCloud.aCopyOf(signedIn).withAccessToken(null).withUsername(null).build()
		val repositoryOfSignedIn = repositoryFor(signedIn)
		val repositoryOfSignedOut = repositoryFor(signedOut)
		inTest.root(signedIn)

		inTest.logout(signedIn)
		inTest.updateCloudContentRepositoryFor(signedOut)
		inTest.resolve(signedIn, "/")

		verify(repositoryOfSignedIn).logout(signedIn)
		verify(repositoryOfSignedOut).resolve(signedIn, "/")
		verify(repositoryOfSignedIn, never()).resolve(any(), any())
	}

	@Test
	fun testRepositoryBuiltBeforeASaveIsNotKept() {
		whenever(factory.cloudContentRepositoryFor(same(usedCloud))).thenAnswer {
			// the save happens while the repository is being built
			inTest.updateCloudContentRepositoryFor(storedCloud)
			repositoryOfUsedCloud
		}

		inTest.resolve(usedCloud, "/vault")
		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfStoredCloud, times(2)).resolve(usedCloud, "/vault")
		verify(repositoryOfUsedCloud, never()).resolve(any(), any())
		verify(factory, times(1)).cloudContentRepositoryFor(same(storedCloud))
	}

	@Test
	fun testRepositoryBuiltAtTheSameTimeAsAnotherOneIsNotKept() {
		val builtFirst = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()
		val builtSecond = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()
		var builds = 0
		whenever(factory.cloudContentRepositoryFor(same(usedCloud))).thenAnswer {
			builds++
			if (builds == 1) {
				// another request for the same connection completes while this build runs
				inTest.resolve(usedCloud, "/other")
				builtFirst
			} else {
				builtSecond
			}
		}

		inTest.resolve(usedCloud, "/vault")
		inTest.resolve(usedCloud, "/vault")

		verify(builtSecond).resolve(usedCloud, "/other")
		verify(builtSecond, times(2)).resolve(usedCloud, "/vault")
		verify(builtFirst, never()).resolve(any(), any())
	}

	@Test
	fun testRequestAfterAFailedBuildBuildsAgain() {
		whenever(factory.cloudContentRepositoryFor(same(usedCloud))).thenThrow(NoAuthenticationProvidedException(usedCloud)).thenReturn(repositoryOfUsedCloud)

		assertThrows(NoAuthenticationProvidedException::class.java) { inTest.resolve(usedCloud, "/vault") }
		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfUsedCloud).resolve(usedCloud, "/vault")
		verify(factory, times(2)).cloudContentRepositoryFor(same(usedCloud))
	}

	@Test
	fun testRemovedCloudForgetsItsStoredCloud() {
		inTest.updateCloudContentRepositoryFor(storedCloud)

		inTest.removeCloudContentRepositoryFor(storedCloud)
		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfUsedCloud).resolve(usedCloud, "/vault")
		verify(factory, never()).cloudContentRepositoryFor(same(storedCloud))
	}

	@Test
	fun testSuccessfulCheckIsNotKept() {
		val enteredCloud = webDavCloud("enteredPassword")
		val repositoryOfEnteredCloud = repositoryFor(enteredCloud)
		whenever(repositoryOfEnteredCloud.checkAuthenticationAndRetrieveCurrentAccount(enteredCloud)).thenReturn("alice")

		inTest.checkAuthenticationAndRetrieveCurrentAccount(enteredCloud)
		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfUsedCloud).resolve(usedCloud, "/vault")
		verify(repositoryOfEnteredCloud, never()).resolve(any(), any())
	}

	@Test
	fun testCheckDoesNotReplaceTheStoredCloud() {
		val enteredCloud = webDavCloud("enteredPassword")
		val repositoryOfEnteredCloud = repositoryFor(enteredCloud)
		whenever(repositoryOfEnteredCloud.checkAuthenticationAndRetrieveCurrentAccount(enteredCloud)).thenReturn("alice")
		inTest.updateCloudContentRepositoryFor(storedCloud)

		inTest.checkAuthenticationAndRetrieveCurrentAccount(enteredCloud)
		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfStoredCloud).resolve(usedCloud, "/vault")
		verify(repositoryOfEnteredCloud, never()).resolve(any(), any())
	}

	@Test
	fun testCheckAfterAFailedCheckWithAWrongUrlChecksTheCorrectedUrl() {
		val wrongUrl = webDavCloud("newPassword", "https://cloud.example.org/wrong")
		val correctedUrl = webDavCloud("newPassword", "https://cloud.example.org/remote.php/webdav")
		val repositoryOfWrongUrl = repositoryFor(wrongUrl)
		val repositoryOfCorrectedUrl = repositoryFor(correctedUrl)
		whenever(repositoryOfWrongUrl.checkAuthenticationAndRetrieveCurrentAccount(wrongUrl)).thenThrow(NotFoundException())
		whenever(repositoryOfCorrectedUrl.checkAuthenticationAndRetrieveCurrentAccount(correctedUrl)).thenReturn("alice")

		assertThrows(NotFoundException::class.java) { inTest.checkAuthenticationAndRetrieveCurrentAccount(wrongUrl) }
		val account = inTest.checkAuthenticationAndRetrieveCurrentAccount(correctedUrl)

		assertEquals("alice", account)
		verify(repositoryOfWrongUrl, times(1)).checkAuthenticationAndRetrieveCurrentAccount(any())
	}

	@Test
	fun testCheckOfAWrongPasswordFailsAlthoughTheCloudIsInUse() {
		val wrongPassword = webDavCloud("wrongPassword")
		val repositoryOfWrongPassword = repositoryFor(wrongPassword)
		whenever(repositoryOfWrongPassword.checkAuthenticationAndRetrieveCurrentAccount(wrongPassword)).thenThrow(WrongCredentialsException(wrongPassword))
		inTest.root(usedCloud)

		assertThrows(WrongCredentialsException::class.java) { inTest.checkAuthenticationAndRetrieveCurrentAccount(wrongPassword) }

		verify(repositoryOfUsedCloud, never()).checkAuthenticationAndRetrieveCurrentAccount(any())
	}

	@Test
	fun testFailedCheckKeepsTheRepositoryInUse() {
		val wrongPassword = webDavCloud("wrongPassword")
		val repositoryOfWrongPassword = repositoryFor(wrongPassword)
		whenever(repositoryOfWrongPassword.checkAuthenticationAndRetrieveCurrentAccount(wrongPassword)).thenThrow(WrongCredentialsException(wrongPassword))
		inTest.root(usedCloud)

		assertThrows(WrongCredentialsException::class.java) { inTest.checkAuthenticationAndRetrieveCurrentAccount(wrongPassword) }
		inTest.resolve(usedCloud, "/vault")

		verify(repositoryOfUsedCloud).resolve(usedCloud, "/vault")
		verify(repositoryOfWrongPassword, never()).resolve(any(), any())
		verify(factory, times(1)).cloudContentRepositoryFor(same(usedCloud))
	}

	@Test
	fun testFailedCheckLeavesNoRepositoryForLaterUse() {
		val wrongUrl = webDavCloud("oldPassword", "https://cloud.example.org/wrong")
		val repositoryOfWrongUrl = repositoryFor(wrongUrl)
		whenever(repositoryOfWrongUrl.checkAuthenticationAndRetrieveCurrentAccount(wrongUrl)).thenThrow(NotFoundException())

		assertThrows(NotFoundException::class.java) { inTest.checkAuthenticationAndRetrieveCurrentAccount(wrongUrl) }
		inTest.root(usedCloud)

		verify(repositoryOfUsedCloud).root(usedCloud)
		verify(repositoryOfWrongUrl, never()).root(any())
	}

	@Test
	fun testCheckAfterAFailedCheckWithAWrongBucketChecksTheCorrectedBucket() {
		val wrongBucket = s3Cloud("wrong-bucket")
		val correctedBucket = s3Cloud("vaults")
		val repositoryOfWrongBucket = repositoryFor(wrongBucket)
		val repositoryOfCorrectedBucket = repositoryFor(correctedBucket)
		whenever(repositoryOfWrongBucket.checkAuthenticationAndRetrieveCurrentAccount(wrongBucket)).thenThrow(NoSuchBucketException())
		whenever(repositoryOfCorrectedBucket.checkAuthenticationAndRetrieveCurrentAccount(correctedBucket)).thenReturn("vaults")

		assertThrows(NoSuchBucketException::class.java) { inTest.checkAuthenticationAndRetrieveCurrentAccount(wrongBucket) }
		val account = inTest.checkAuthenticationAndRetrieveCurrentAccount(correctedBucket)

		assertEquals("vaults", account)
	}

	@Test
	fun testCheckOfACloudWithoutEnteredSettingsUsesTheRepositoryInUse() {
		val localStorage = LocalStorageCloud.aLocalStorage().withId(4L).withRootUri("content://storage/root").build()
		inTest.root(localStorage)

		inTest.checkAuthenticationAndRetrieveCurrentAccount(localStorage)

		verify(repositoryOfUsedCloud).checkAuthenticationAndRetrieveCurrentAccount(localStorage)
		verify(factory, times(1)).cloudContentRepositoryFor(any())
	}

	private fun repositoryFor(cloud: Cloud): CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile> {
		val repository = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()
		whenever(factory.cloudContentRepositoryFor(same(cloud))).thenReturn(repository)
		return repository
	}

	private val fileToWrite = mock<CloudFile> { on { cloud } doReturn usedCloud }

	private fun failingWrite(failure: Exception) {
		whenever(repositoryOfUsedCloud.write(same(fileToWrite), any(), any(), any(), any())).thenThrow(failure)
	}

	private fun write() = inTest.write(fileToWrite, mock(), mock(), false, 1L)

	private fun webDavCloud(password: String): WebDavCloud {
		return WebDavCloud.aWebDavCloudCloud() //
			.withId(3L) //
			.withUrl("https://cloud.example.org/remote.php/webdav") //
			.withUsername("alice") //
			.withPassword(password) //
			.build()
	}

	private fun webDavCloudWithCertificate(cloud: WebDavCloud, certificate: String = "AAAA"): WebDavCloud {
		return WebDavCloud.aCopyOf(cloud).withCertificate("-----BEGIN CERTIFICATE-----\n$certificate-----END CERTIFICATE-----").build()
	}

	private fun vaultOn(cloud: Cloud): Vault {
		return Vault.aVault().withId(1L).withName("vault").withPath("/vault").withCloud(cloud).withPosition(1).build()
	}

	// a vault repository resolves its location while it is built, with the cloud the vault was unlocked with
	private fun cryptoCloudOf(vault: Vault): CryptoCloud {
		val cryptoCloud = mock<CryptoCloud>()
		whenever(cryptoCloud.type()).thenReturn(CloudType.CRYPTO)
		whenever(cryptoCloud.vault).thenReturn(vault)
		val repositoryOfVault = mock<CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>>()
		whenever(factory.cloudContentRepositoryFor(same(cryptoCloud))).thenAnswer {
			inTest.resolve(vault.cloud, vault.path)
			repositoryOfVault
		}
		return cryptoCloud
	}

	private fun webDavCloud(password: String, url: String): WebDavCloud {
		return WebDavCloud.aCopyOf(webDavCloud(password)).withUrl(url).build()
	}

	private fun s3Cloud(bucket: String): S3Cloud {
		return S3Cloud.aS3Cloud() //
			.withId(5L) //
			.withAccessKey("accessKey") //
			.withSecretKey("secretKey") //
			.withS3Bucket(bucket) //
			.withS3Endpoint("https://s3.example.org") //
			.withS3Region("eu-central-1") //
			.withDisplayName("S3") //
			.build()
	}

	companion object {

		// each with an IOException in its chain, which alone would count as a transport failure
		@JvmStatic
		fun failuresThatKeepTheirOwnReason(): List<Exception> = listOf(
			NoNetworkException(IOException()),
			WrongCredentialsException(mock<Cloud>()).apply { initCause(IOException()) },
			ServerRefusedException(500, IOException()),
			CloudNodeAlreadyExistsException("a").apply { initCause(IOException()) },
			CancellationException(IOException("Canceled")),
			FatalBackendException(FileNotFoundException())
		)
	}
}
