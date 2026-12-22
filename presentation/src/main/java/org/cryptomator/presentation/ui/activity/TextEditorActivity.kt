package org.cryptomator.presentation.ui.activity

import android.view.Menu
import android.view.MenuItem
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.widget.SearchView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.cryptomator.generator.Activity
import org.cryptomator.generator.InjectIntent
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.ActivityLayoutBinding
import org.cryptomator.presentation.di.viewModelComponent
import org.cryptomator.presentation.intent.TextEditorIntent
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.ui.dialog.GenericProgressDialog
import org.cryptomator.presentation.ui.dialog.UnsavedChangesDialog
import org.cryptomator.presentation.ui.fragment.TextEditorFragment
import org.cryptomator.presentation.util.requestCollectionAfterLock
import org.cryptomator.presentation.viewmodel.TextEditorState
import org.cryptomator.presentation.viewmodel.TextEditorViewModel

@Activity(debugModeStrip = false)
class TextEditorActivity : BaseActivity<ActivityLayoutBinding>(ActivityLayoutBinding::inflate),
	SearchView.OnQueryTextListener {

	@InjectIntent
	lateinit var textEditorIntent: TextEditorIntent

	private val viewModel: TextEditorViewModel by viewModels {
		viewModelFactory { initializer { viewModelComponent().textEditorViewModelFactory().create(textEditorIntent.textFile()) } }
	}

	override fun setupView() {
		setupToolbar()
		setupBackPressedCallback()
		setupUnsavedChangesAnswer()
		// not in render: the editor closes at once also in the background
		lifecycleScope.launch {
			viewModel.state.first { it.saved }
			closeAfterSave()
		}
		lifecycleScope.launch {
			viewModel.state.first { it.closedByLock }
			closeAfterLock()
		}
		renderWhileStarted(viewModel.state, ::render)
	}

	private fun setupUnsavedChangesAnswer() {
		supportFragmentManager.setFragmentResultListener(UnsavedChangesDialog.ANSWER, this) { _, answer ->
			if (answer.getBoolean(UnsavedChangesDialog.SAVE)) {
				viewModel.save(textEditorFragment().textFileContent)
			} else {
				viewModel.unsavedChangesDiscarded()
				performDefaultBackPressed(backPressedCallback)
			}
		}
	}

	private fun render(state: TextEditorState) {
		supportFragmentManager.renderDialog(SAVE_PROGRESS, state.saving) { GenericProgressDialog.create(ProgressModel.GENERIC, locksOrientation = false) }
		supportFragmentManager.renderDialog(UNSAVED_CHANGES, state.askingUnsavedChanges) { UnsavedChangesDialog() }
		state.error?.let {
			exceptionMappings.handle(this, it)
			viewModel.errorShown()
		}
	}

	private fun closeAfterSave() {
		if (!isFinishing) {
			showMessage(R.string.screen_text_editor_save_success)
			finish()
		}
	}

	override fun createFragment(): Fragment? = if (viewModel.state.value.closedByLock) null else TextEditorFragment()

	private val backPressedCallback = object : OnBackPressedCallback(true) {
		override fun handleOnBackPressed() {
			if (!viewModel.askBeforeClosing(textEditorFragment().textFileContent)) {
				performDefaultBackPressed(this)
			}
		}
	}

	private fun setupBackPressedCallback() {
		onBackPressedDispatcher.addCallback(this, backPressedCallback)
	}

	override fun onCreateOptionsMenu(menu: Menu): Boolean {
		super.onCreateOptionsMenu(menu)

		menu.findItem(R.id.action_search)
			.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
				override fun onMenuItemActionExpand(p0: MenuItem): Boolean {
					menu.findItem(R.id.action_search_previous).isVisible = true
					menu.findItem(R.id.action_search_next).isVisible = true
					return true
				}

				override fun onMenuItemActionCollapse(p0: MenuItem): Boolean {
					invalidateOptionsMenu()
					return true
				}
			})
		return true
	}

	override fun getCustomMenuResource(): Int = R.menu.menu_text_editor

	override fun onMenuItemSelected(itemId: Int): Boolean = when (itemId) {
		R.id.action_save_changes -> {
			viewModel.save(textEditorFragment().textFileContent)
			true
		}
		R.id.action_search_previous -> {
			textEditorFragment().onPreviousQuery()
			true
		}
		R.id.action_search_next -> {
			textEditorFragment().onNextQuery()
			true
		}
		else -> {
			super.onMenuItemSelected(itemId)
		}
	}

	override fun onQueryTextSubmit(query: String): Boolean {
		textEditorFragment().onQueryText(query)
		return true
	}

	override fun onQueryTextChange(query: String): Boolean {
		if (sharedPreferencesHandler.useLiveSearch()) {
			textEditorFragment().onQueryText(query)
		}

		return true
	}

	override fun onPrepareOptionsMenu(menu: Menu): Boolean {
		val searchView = menu.findItem(R.id.action_search).actionView as SearchView
		searchView.setOnQueryTextListener(this)
		// keeps the search term out of the saved state, which Android stores outside the app
		searchView.isSaveFromParentEnabled = false

		return super.onPrepareOptionsMenu(menu)
	}

	private fun setupToolbar() {
		binding.mtToolbar.toolbar.title = textEditorIntent.textFile().name
		setSupportActionBar(binding.mtToolbar.toolbar)
	}

	override fun vaultExpectedToBeUnlocked() {
		viewModel.onVaultLocked()
	}

	/** Runs also in the background. The text and the file name leave the screen before the close animation. */
	private fun closeAfterLock() {
		binding.mtToolbar.toolbar.title = null
		binding.mtToolbar.toolbar.collapseActionView()
		(getCurrentFragment(R.id.fragment_container) as? TextEditorFragment)?.clearAfterLock()
		finish()
	}

	override fun onDestroy() {
		if (isChangingConfigurations) {
			// not in the fragment's onDestroyView: detached by then, the field has lost its focus and may have lost its selection
			(getCurrentFragment(R.id.fragment_container) as? TextEditorFragment)?.keepField()
		}
		val closedByLock = viewModel.state.value.closedByLock
		super.onDestroy()
		if (closedByLock) {
			requestCollectionAfterLock()
		}
	}

	private fun textEditorFragment(): TextEditorFragment = getCurrentFragment(R.id.fragment_container) as TextEditorFragment

	companion object {

		private const val SAVE_PROGRESS = "saveProgress"
		private const val UNSAVED_CHANGES = "unsavedChanges"
	}
}
