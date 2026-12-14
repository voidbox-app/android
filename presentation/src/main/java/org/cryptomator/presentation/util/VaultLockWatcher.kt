package org.cryptomator.presentation.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import org.cryptomator.data.cloud.crypto.CryptoCloud
import org.cryptomator.domain.repository.VaultRepository
import org.cryptomator.presentation.CryptomatorApp
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.service.CryptorsService
import javax.inject.Inject
import kotlin.concurrent.thread

/**
 * Tells a screen that shows a decrypted file when the vault holding that file is locked, by any lock path: "Lock all"
 * in the notification, the auto-lock timeout, screen off, the vault list, the app removed from recents. All of them
 * end in [CryptorsService], which announces each change of the unlocked vaults with
 * [CryptorsService.UNLOCKED_VAULTS_CHANGED], sent after the vault's key has left the list of unlocked vaults; on each
 * one the watcher asks [VaultRepository.assertUnlocked] whether the file's vault is still unlocked, the check the file
 * browser uses. The announcement reaches a started watcher on the main thread, also while its screen is in the
 * background.
 */
class VaultLockWatcher @Inject constructor(private val context: Context, private val vaultRepository: VaultRepository) {

	private var receiver: BroadcastReceiver? = null

	/** [onLocked] runs once, on the main thread; the watcher stops itself before it. */
	fun start(file: CloudFileModel, onLocked: () -> Unit) {
		stop()
		receiver = object : BroadcastReceiver() {
			override fun onReceive(context: Context, intent: Intent) {
				// nothing after stop(), also for an announcement already on its way
				if (receiver === this && isVaultLocked(file)) {
					stop()
					onLocked()
				}
			}
		}.also { LocalBroadcastManager.getInstance(context).registerReceiver(it, IntentFilter(CryptorsService.UNLOCKED_VAULTS_CHANGED)) }
	}

	fun stop() {
		receiver?.let { LocalBroadcastManager.getInstance(context).unregisterReceiver(it) }
		receiver = null
	}

	/**
	 * Only the file's own vault counts: locking or unlocking another vault leaves the screen open. A file that is not
	 * in a vault has none to check; then the screen closes when every vault is locked, the rule of
	 * BaseActivity.onResume. The injected Context is the application (ApplicationModule).
	 */
	internal fun isVaultLocked(file: CloudFileModel): Boolean {
		val vault = (file.toCloudNode().cloud as? CryptoCloud)?.vault ?: return (context as CryptomatorApp).allVaultsLocked()
		return try {
			vaultRepository.assertUnlocked(vault)
			false
		} catch (e: Exception) {
			// a missing cryptor, or anything else that keeps the vault from answering: closing is the safe side
			true
		}
	}
}

/**
 * For a screen that let go of decrypted content because its vault was locked. Some of it is only freed by a garbage
 * collection: in the image viewer, bitmaps the app cannot recycle itself (ZoomImage's tiles), the native copies of
 * dropped region decoders and an animation's buffers; in the PDF viewer, the page bitmaps dropped from its cache
 * earlier, which it leaves to the collector since a view may still show them (PdfPages); in the media player, the
 * buffers it allocated on the Java heap; in the text editor, the strings that held the text. This asks for two, on a
 * background thread, after the current main-thread message, in which a finishing activity's window is removed: the
 * first finds the objects unreachable, cleaners then free their native memory and drop the references that keep
 * further Java objects (an animation's file bytes) alive, and the second collects those. Best effort: the runtime may
 * postpone or skip an explicit collection, nothing tells when a cleaner has run, and freed memory is not overwritten.
 */
fun requestCollectionAfterLock() {
	Handler(Looper.getMainLooper()).post {
		thread(name = "CollectAfterLock") {
			Runtime.getRuntime().gc()
			Runtime.getRuntime().runFinalization()
			Runtime.getRuntime().gc()
		}
	}
}
