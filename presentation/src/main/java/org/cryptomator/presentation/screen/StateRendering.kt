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
