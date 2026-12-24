package org.cryptomator.presentation.screen

import androidx.activity.ComponentActivity
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Renders the current state and subsequent updates while the Activity is at least STARTED.
 *
 * Uses a non-immediate dispatcher to avoid rendering during a fragment
 * transaction, where [renderDialog] would fail.
 */
fun <S> ComponentActivity.renderWhileStarted(state: StateFlow<S>, render: (S) -> Unit) = collectWhileStarted(state, render)

/**
 * Renders what a Fragment draws itself while its view is at least STARTED.
 * Call from `onViewCreated`. Dialogs stay with the Activity.
 */
fun <S> Fragment.renderWhileStarted(state: StateFlow<S>, render: (S) -> Unit) = viewLifecycleOwner.collectWhileStarted(state, render)

private fun <S> LifecycleOwner.collectWhileStarted(state: StateFlow<S>, render: (S) -> Unit) {
	lifecycleScope.launch(Dispatchers.Main) {
		repeatOnLifecycle(Lifecycle.State.STARTED) { state.collect(render) }
	}
}

/**
 * Calls [close] as soon as the vault of the screen is locked, whether the screen is visible or not, so that nothing
 * decrypted stays on it.
 */
fun ComponentActivity.closeAtOnceWhenVaultLocks(state: StateFlow<VaultContentState>, close: () -> Unit) = closeAtOnceWhen(state, { it.closedByLock }, close)

/**
 * Calls [close] as soon as [isDone] says that the screen has finished its work, whether the screen is visible or not.
 * [close] shows a message only if the screen is visible.
 *
 * Temporary, until the data layer keeps the state of operations (epic #164): today only the ViewModel that started the
 * work knows that it is done, so a finished screen waiting for the user could be re-created as an unfinished one.
 */
fun <S> ComponentActivity.closeAtOnceWhenWorkIsDone(state: StateFlow<S>, isDone: (S) -> Boolean, close: () -> Unit) = closeAtOnceWhen(state, isDone, close)

private fun <S> ComponentActivity.closeAtOnceWhen(state: StateFlow<S>, reached: (S) -> Boolean, close: () -> Unit) {
	lifecycleScope.launch {
		state.first(reached)
		close()
	}
}

/**
 * Keeps the dialog identified by [tag] in sync with [visible].
 * Call only from [renderWhileStarted].
 */
fun FragmentManager.renderDialog(tag: String, visible: Boolean, create: () -> DialogFragment) {
	val dialog = findFragmentByTag(tag) as DialogFragment?
	if (visible && dialog == null) {
		create().showNow(this, tag)
	} else if (!visible) {
		dialog?.dismissNow()
	}
}
