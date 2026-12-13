package org.cryptomator.presentation.util

import org.cryptomator.data.cloud.crypto.CryptoCloud
import org.cryptomator.domain.repository.VaultRepository
import org.cryptomator.presentation.model.ImagePreviewFilesStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The images the viewer pages through, handed from the file browser to the viewer in memory only: the list holds the
 * decrypted names and paths, so it is never written to disk, and for a large folder it is too big for an Intent. Each
 * viewer gets its own list under a random key that its Intent carries, so a recreated viewer finds its list again and
 * a second viewer never sees another's. A list goes when its viewer finishes and when the vault of its images is
 * locked (CryptorsService); after process death there is none.
 */
@Singleton
class ImagePreviewLists @Inject constructor(private val vaultRepository: VaultRepository) {

	private val lists = ConcurrentHashMap<String, ImagePreviewFilesStore>()

	/** Returns the key under which the viewer finds the list. */
	fun put(list: ImagePreviewFilesStore): String {
		val key = UUID.randomUUID().toString()
		lists[key] = list
		return key
	}

	fun get(key: String): ImagePreviewFilesStore? = lists[key]

	fun remove(key: String) {
		lists.remove(key)
	}

	fun clear() {
		lists.clear()
	}

	/** A list of images outside a vault has no vault to check; it goes with [clear] when every vault is locked. */
	fun evictLockedVaults() {
		lists.values.removeIf { list ->
			val vault = (list.cloudFileModels.getOrNull(list.index)?.toCloudNode()?.cloud as? CryptoCloud)?.vault ?: return@removeIf false
			try {
				vaultRepository.assertUnlocked(vault)
				false
			} catch (e: Exception) {
				true
			}
		}
	}
}
