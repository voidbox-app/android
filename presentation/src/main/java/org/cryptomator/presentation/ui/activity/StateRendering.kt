package org.cryptomator.presentation.ui.activity

import androidx.activity.ComponentActivity
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Not on the immediate dispatcher, which lifecycleScope uses by itself: a state change inside a fragment transaction
 * would be rendered within it, and [renderDialog] throws there.
 */
fun <S> ComponentActivity.renderWhileStarted(state: StateFlow<S>, render: (S) -> Unit) {
	lifecycleScope.launch(Dispatchers.Main) {
		repeatOnLifecycle(Lifecycle.State.STARTED) { state.collect(render) }
	}
}

/** Only from [renderWhileStarted]. */
fun FragmentManager.renderDialog(tag: String, visible: Boolean, create: () -> DialogFragment) {
	val dialog = findFragmentByTag(tag) as DialogFragment?
	if (visible && dialog == null) {
		create().showNow(this, tag)
	} else if (!visible) {
		dialog?.dismissNow()
	}
}
