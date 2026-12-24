package org.cryptomator.presentation.screen

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancelChildren
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.util.VaultLockWatcher

interface VaultContentState {

	val closedByLock: Boolean
}

/**
 * Base ViewModel for screens displaying vault file contents.
 *
 * When the vault locks, cancels running operations, calls [discardContent]
 * and transitions to the terminal state returned by [closedByLock].
 *
 * Subclasses must call [closeWhenLocked] after initialising their fields,
 * use [updateUnlessLocked] for state updates and call [update]
 * only in [onCleared].
 */
abstract class VaultContentViewModel<S : VaultContentState>(
	initial: S,
	operations: OperationRunner,
	private val vaultLockWatcher: VaultLockWatcher,
) : ScreenViewModel<S>(initial, operations) {

	/** Called by the subclass, not here: a vault that is already locked calls [discardContent], which needs the subclass's fields. */
	protected fun closeWhenLocked(file: CloudFileModel) {
		vaultLockWatcher.start(file, ::onVaultLocked)
		if (vaultLockWatcher.isVaultLocked(file)) {
			onVaultLocked()
		}
	}

	protected fun updateUnlessLocked(change: (S) -> S) = update { if (it.closedByLock) it else change(it) }

	fun onVaultLocked() {
		if (current.closedByLock) {
			return
		}
		vaultLockWatcher.stop()
		viewModelScope.coroutineContext.cancelChildren()
		discardContent()
		update(::closedByLock)
	}

	/** Deletes the decrypted files of the screen and drops the content held outside the state. */
	protected abstract fun discardContent()

	/** [state] without any content of the vault, closed by the lock. */
	protected abstract fun closedByLock(state: S): S

	// Decrypted copies in the cache stay when a screen is closed, as another app may still be reading a shared one. They are deleted when the last vault
	// is locked, by the lock of their own vault while the screen is open, or at the next start of the app; epic #45 ("Decrypt in memory: no plaintext on
	// disk") removes them for good.
	override fun onCleared() = vaultLockWatcher.stop()
}
