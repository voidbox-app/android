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
import org.cryptomator.domain.Vault
import org.cryptomator.domain.WebDavCloud
import org.cryptomator.domain.exception.BackendException
import org.cryptomator.domain.exception.CancellationException
import org.cryptomator.domain.exception.CloudNodeAlreadyExistsException
import org.cryptomator.domain.exception.NoNetworkException
import org.cryptomator.domain.exception.ServerRefusedException
import org.cryptomator.domain.exception.authentication.AuthenticationException
import org.cryptomator.domain.repository.CloudContentRepository
import org.cryptomator.domain.repository.RandomAccessContent
import org.cryptomator.domain.usecases.ProgressAware
import org.cryptomator.domain.usecases.cloud.DataSource
import org.cryptomator.domain.usecases.cloud.DownloadState
import org.cryptomator.domain.usecases.cloud.UploadState
import org.cryptomator.util.ExceptionUtil
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.util.Collections
import java.util.WeakHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DispatchingCloudContentRepository @Inject constructor(
	private val cloudContentRepositoryFactories: CloudContentRepositoryFactories,
	private val networkConnectionCheck: NetworkConnectionCheck,
	private val cryptoCloudContentRepositoryFactory: CryptoCloudContentRepositoryFactory
) : CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile> {

	// single calls are synchronized by the map itself, everything that reads and then writes holds its lock
	private val delegates: MutableMap<Cloud, CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile>> = Collections.synchronizedMap(WeakHashMap())

	// the settings last saved or used for this session per connection, guarded by the lock of delegates: nodes of an
	// unlocked vault keep carrying the cloud the vault was unlocked with, so a repository is built from these instead
	private val cloudsInUse: MutableMap<Cloud, Cloud> = HashMap()

	// counts changes of cloudsInUse and removed connections, guarded by the lock of delegates: a repository whose build
	// began before a change is not kept
	private var changes = 0L

	// type and id of connections removed in this process, guarded by the lock of delegates: settings for this session
	// do not bring them back
	private val removedConnections: MutableSet<Pair<CloudType?, Long>> = HashSet()

	// type and id of connections whose settings in cloudsInUse came from useCloudForThisSession, not from a save, guarded
	// by the lock of delegates
	private val connectionsUsedForThisSession: MutableSet<Pair<CloudType?, Long>> = HashSet()

	@Throws(BackendException::class)
	override fun root(cloud: Cloud): CloudFolder {
		return try {
			networkConnectionCheck.assertConnectionIsPresent(cloud)
			delegateFor(cloud).root(cloud)
		} catch (e: AuthenticationException) {
			delegates.remove(cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun resolve(cloud: Cloud, path: String): CloudFolder {
		return try {
			// do not check for network connection
			delegateFor(cloud).resolve(cloud, path)
		} catch (e: AuthenticationException) {
			delegates.remove(cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun file(parent: CloudFolder, name: String): CloudFile {
		return try {
			parent.cloud?.let { networkConnectionCheck.assertConnectionIsPresent(it) } ?: throw IllegalStateException("Parent's cloud shouldn't be null")
			delegateFor(parent).file(parent, name)
		} catch (e: AuthenticationException) {
			delegates.remove(parent.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun file(parent: CloudFolder, name: String, size: Long?): CloudFile {
		return try {
			parent.cloud?.let { networkConnectionCheck.assertConnectionIsPresent(it) } ?: throw IllegalStateException("Parent's cloud shouldn't be null")
			delegateFor(parent).file(parent, name, size)
		} catch (e: AuthenticationException) {
			delegates.remove(parent.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun folder(parent: CloudFolder, name: String): CloudFolder {
		return try {
			parent.cloud?.let { networkConnectionCheck.assertConnectionIsPresent(it) } ?: throw IllegalStateException("Parent's cloud shouldn't be null")
			delegateFor(parent).folder(parent, name)
		} catch (e: AuthenticationException) {
			delegates.remove(parent.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun exists(node: CloudNode): Boolean {
		return try {
			node.cloud?.let { networkConnectionCheck.assertConnectionIsPresent(it) } ?: throw IllegalStateException("Parent's cloud shouldn't be null")
			delegateFor(node).exists(node)
		} catch (e: AuthenticationException) {
			delegates.remove(node.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun list(folder: CloudFolder): List<CloudNode> {
		return try {
			folder.cloud?.let { networkConnectionCheck.assertConnectionIsPresent(it) } ?: throw IllegalStateException("Parent's cloud shouldn't be null")
			delegateFor(folder).list(folder)
		} catch (e: AuthenticationException) {
			delegates.remove(folder.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun create(folder: CloudFolder): CloudFolder {
		return try {
			folder.cloud?.let { networkConnectionCheck.assertConnectionIsPresent(it) } ?: throw IllegalStateException("Parent's cloud shouldn't be null")
			delegateFor(folder).create(folder)
		} catch (e: AuthenticationException) {
			delegates.remove(folder.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun move(source: CloudFolder, target: CloudFolder): CloudFolder {
		return try {
			source.cloud?.let { networkConnectionCheck.assertConnectionIsPresent(it) } ?: throw IllegalStateException("Parent's cloud shouldn't be null")
			require(source.cloud == target.cloud) { "Cloud of parameters must match" }
			delegateFor(source).move(source, target)
		} catch (e: AuthenticationException) {
			delegates.remove(source.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun move(source: CloudFile, target: CloudFile): CloudFile {
		return try {
			source.cloud?.let { networkConnectionCheck.assertConnectionIsPresent(it) } ?: throw IllegalStateException("Parent's cloud shouldn't be null")
			require(source.cloud == target.cloud) { "Cloud of parameters must match" }
			delegateFor(source).move(source, target)
		} catch (e: AuthenticationException) {
			delegates.remove(source.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun write(file: CloudFile, data: DataSource, progressAware: ProgressAware<UploadState>, replace: Boolean, size: Long): CloudFile {
		return try {
			val cloud = file.cloud?.also { networkConnectionCheck.assertConnectionIsPresent(it) } ?: throw IllegalStateException("Parent's cloud shouldn't be null")
			try {
				delegateFor(file).write(file, data, progressAware, replace, size)
			} catch (e: Exception) {
				throw noNetworkIfGone(cloud, e)
			}
		} catch (e: AuthenticationException) {
			delegates.remove(file.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun read(file: CloudFile, encryptedTmpFile: File?, data: OutputStream, progressAware: ProgressAware<DownloadState>) {
		try {
			file.cloud?.let { networkConnectionCheck.assertConnectionIsPresent(it) } ?: throw IllegalStateException("Parent's cloud shouldn't be null")
			delegateFor(file).read(file, encryptedTmpFile, data, progressAware)
		} catch (e: AuthenticationException) {
			delegates.remove(file.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun openRandomAccess(file: CloudFile): RandomAccessContent {
		try {
			// no network check: offline copies are read without a connection
			return delegateFor(file).openRandomAccess(file)
		} catch (e: AuthenticationException) {
			delegates.remove(file.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun delete(node: CloudNode) {
		try {
			node.cloud?.let { networkConnectionCheck.assertConnectionIsPresent(it) } ?: throw IllegalStateException("Parent's cloud shouldn't be null")
			delegateFor(node).delete(node)
		} catch (e: AuthenticationException) {
			delegates.remove(node.cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun checkAuthenticationAndRetrieveCurrentAccount(cloud: Cloud): String {
		if (isConfiguredByEnteredSettings(cloud)) {
			// the settings to check are the ones in this cloud, while a repository in use keeps the ones it was built
			// from; the repository built here is not kept, so a failed check leaves nothing behind
			networkConnectionCheck.assertConnectionIsPresent(cloud)
			return createCloudContentRepositoryFor(cloud).checkAuthenticationAndRetrieveCurrentAccount(cloud)
		}
		return try {
			networkConnectionCheck.assertConnectionIsPresent(cloud)
			delegateFor(cloud).checkAuthenticationAndRetrieveCurrentAccount(cloud)
		} catch (e: AuthenticationException) {
			delegates.remove(cloud)
			throw e
		}
	}

	@Throws(BackendException::class)
	override fun logout(cloud: Cloud) {
		delegateFor(cloud).logout(cloud)
		removeCloudContentRepositoryFor(cloud)
	}

	fun removeCloudContentRepositoryFor(cloud: Cloud) {
		val vaultsOfCloud = ArrayList<Vault>()
		synchronized(delegates) {
			cloudsInUse.remove(cloud)
			cloud.id()?.let {
				removedConnections.add(cloud.type() to it)
				connectionsUsedForThisSession.remove(cloud.type() to it)
			}
			changes++
			val clouds = delegates.keys.iterator()
			while (clouds.hasNext()) {
				val current = clouds.next()
				if (cloud == current) {
					clouds.remove()
				} else if (cloudIsDelegateOfCryptoCloud(current, cloud)) {
					vaultsOfCloud.add((current as CryptoCloud).vault)
				}
			}
		}
		// without the lock: deregistering notifies listeners that may take long
		vaultsOfCloud.forEach { cryptoCloudContentRepositoryFactory.deregisterCryptor(it, false) }
	}

	fun updateCloudContentRepositoryFor(cloud: Cloud) {
		synchronized(delegates) {
			cloud.id()?.let {
				removedConnections.remove(cloud.type() to it)
				connectionsUsedForThisSession.remove(cloud.type() to it)
			}
			useForFurtherRequests(cloud)
			val clouds = delegates.keys.iterator()
			while (clouds.hasNext()) {
				val current = clouds.next()
				if (cloudIsDelegateOfCryptoCloud(current, cloud)) {
					cryptoCloudContentRepositoryFactory.updateCloudInCryptor((current as CryptoCloud).vault, cloud)
				}
			}
		}
	}

	/**
	 * Uses [cloud], the stored connection plus a certificate accepted for this session, until the connection is saved or
	 * removed or the app process ends. A later call replaces the certificate accepted before. Returns false and changes
	 * nothing if the connection was removed, if settings saved in the meantime carry a certificate, or if settings saved
	 * or used in the meantime differ from it in URL, user name or password.
	 */
	fun useCloudForThisSession(cloud: WebDavCloud): Boolean {
		synchronized(delegates) {
			val connection = cloud.type() to (cloud.id() ?: return false)
			if (removedConnections.contains(connection)) {
				return false
			}
			val inUse = cloudsInUse[cloud]
			if (inUse != null && !onlyTheCertificateDiffers(inUse, cloud)) {
				return false
			}
			if (inUse is WebDavCloud && inUse.certificate() != null && !connectionsUsedForThisSession.contains(connection)) {
				return false
			}
			useForFurtherRequests(cloud)
			connectionsUsedForThisSession.add(connection)
			return true
		}
	}

	private fun onlyTheCertificateDiffers(inUse: Cloud, cloud: WebDavCloud): Boolean {
		return inUse is WebDavCloud //
			&& inUse.url() == cloud.url() //
			&& inUse.username() == cloud.username() //
			&& inUse.password() == cloud.password()
	}

	// the caller holds the lock of delegates; the next request builds the repository from this cloud
	private fun useForFurtherRequests(cloud: Cloud) {
		// put alone would keep the first object stored for this connection as the key
		cloudsInUse.remove(cloud)
		cloudsInUse[cloud] = cloud
		delegates.remove(cloud)
		changes++
	}

	private fun cloudIsDelegateOfCryptoCloud(potentialCryptoCloud: Cloud, cloud: Cloud): Boolean {
		if (potentialCryptoCloud is CryptoCloud) {
			val delegate = potentialCryptoCloud.vault.cloud
			return cloud == delegate
		}
		return false
	}

	private fun isConfiguredByEnteredSettings(cloud: Cloud): Boolean {
		return cloud.type() == CloudType.WEBDAV || cloud.type() == CloudType.S3
	}

	private fun delegateFor(cloudNode: CloudNode): CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile> {
		return cloudNode.cloud?.let {
			delegateFor(it)
		} ?: throw IllegalStateException("CloudNode's cloud shouldn't be null")
	}

	/**
	 * A write that loses the network on its way rarely fails as such: the HTTP client connects anew and reports the
	 * failed connect, or the connection breaks before the system reports the loss. If the device has no network by the
	 * time the failure arrives, it is reported as no network. An answer of the server, a failed sign-in, a cancellation
	 * reported as `CancellationException` and a missing local file keep their own failure.
	 */
	private fun noNetworkIfGone(cloud: Cloud, e: Exception): Exception {
		val transportFailure = ExceptionUtil.contains(e, IOException::class.java) && NOT_TRANSPORT_FAILURES.none { ExceptionUtil.contains(e, it) }
		return if (transportFailure && cloud.requiresNetwork() && !networkConnectionCheck.isPresent) NoNetworkException(e) else e
	}

	private fun delegateFor(cloud: Cloud): CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile> {
		while (true) {
			val (source, changesBeforeBuild) = synchronized(delegates) {
				val source = cloudsInUse[cloud] ?: cloud
				delegates[source]?.let { return it }
				source to changes
			}
			// built without the lock: building may take long and may call back into this class
			val repository = createCloudContentRepositoryFor(source)
			synchronized(delegates) {
				delegates[source]?.let { return it }
				if (changes == changesBeforeBuild) {
					delegates[source] = repository
					return repository
				}
			}
		}
	}

	private fun createCloudContentRepositoryFor(cloud: Cloud): CloudContentRepository<Cloud, CloudNode, CloudFolder, CloudFile> {
		for (cloudContentRepositoryFactory in cloudContentRepositoryFactories) {
			if (cloudContentRepositoryFactory.supports(cloud)) {
				return cloudContentRepositoryFactory.cloudContentRepositoryFor(cloud)
			}
		}
		throw IllegalStateException("Unsupported cloud $cloud")
	}

	companion object {

		private val NOT_TRANSPORT_FAILURES = listOf(
			NoNetworkException::class.java,
			AuthenticationException::class.java,
			ServerRefusedException::class.java,
			CloudNodeAlreadyExistsException::class.java,
			CancellationException::class.java,
			FileNotFoundException::class.java
		)
	}
}
