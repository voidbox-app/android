package org.cryptomator.presentation.ui.activity

import android.view.Menu
import android.view.MenuItem
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SearchView
import androidx.fragment.app.Fragment
import org.cryptomator.generator.Activity
import org.cryptomator.generator.InjectIntent
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.ActivityLayoutBinding
import org.cryptomator.presentation.intent.TextEditorIntent
import org.cryptomator.presentation.licensing.LicenseEnforcer
import org.cryptomator.presentation.presenter.TextEditorPresenter
import org.cryptomator.presentation.ui.activity.view.TextEditorView
import org.cryptomator.presentation.ui.dialog.UnsavedChangesDialog
import org.cryptomator.presentation.ui.fragment.TextEditorFragment
import org.cryptomator.presentation.util.VaultLockWatcher
import org.cryptomator.presentation.util.requestCollectionAfterLock
import javax.inject.Inject

@Activity
class TextEditorActivity : BaseActivity<ActivityLayoutBinding>(ActivityLayoutBinding::inflate),
	TextEditorView,
	UnsavedChangesDialog.Callback,
	SearchView.OnQueryTextListener {

	@Inject
	lateinit var textEditorPresenter: TextEditorPresenter

	@Inject
	lateinit var licenseEnforcer: LicenseEnforcer

	@InjectIntent
	lateinit var textEditorIntent: TextEditorIntent

	@Inject
	lateinit var vaultLockWatcher: VaultLockWatcher

	private var closedByLock = false
	private var unsavedChangesDialog: AlertDialog? = null

	private fun hasWriteAccess(): Boolean {
		return licenseEnforcer.hasWriteAccess()
	}

	override val textFileContent: String
		get() = textEditorFragment().textFileContent

	override fun setupView() {
		val file = textEditorIntent.textFile()
		textEditorPresenter.setTextFile(file)
		setupToolbar()
		setupBackPressedCallback()
		vaultLockWatcher.start(file) { closeAfterLock() }
		// no announcement comes for a lock that happened before, e.g. an editor restored after process death while
		// another vault is unlocked; checked before the editor's fragment is added and reads the file
		if (vaultLockWatcher.isVaultLocked(file)) {
			closeAfterLock()
		}
	}

	override fun createFragment(): Fragment? = if (closedByLock) null else TextEditorFragment()

	private val backPressedCallback = object : OnBackPressedCallback(true) {
		override fun handleOnBackPressed() {
			if (!hasWriteAccess()) {
				performBackPressed()
				return
			}
			textEditorPresenter.onBackPressed()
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
			textEditorPresenter.saveChanges()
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

		menu.findItem(R.id.action_save_changes).isVisible = hasWriteAccess()

		return super.onPrepareOptionsMenu(menu)
	}

	private fun setupToolbar() {
		binding.mtToolbar.toolbar.title = textEditorIntent.textFile().name
		setSupportActionBar(binding.mtToolbar.toolbar)
	}

	override fun performBackPressed() {
		performDefaultBackPressed(backPressedCallback)
	}

	override fun showUnsavedChangesDialog() {
		unsavedChangesDialog = UnsavedChangesDialog.withContext(this).show()
	}

	override fun displayTextFileContent(textFileContent: String) {
		textEditorFragment().displayTextFileContent(textFileContent)
		if (!hasWriteAccess()) {
			textEditorFragment().setReadOnly()
		}
	}

	override fun onSaveChangesClicked() {
		textEditorPresenter.saveChanges()
	}

	override fun onDiscardChangesClicked() {
		performBackPressed()
	}

	override fun vaultExpectedToBeUnlocked() {
		closeAfterLock()
	}

	/**
	 * The vault of the edited file is locked. Its key is gone, so the text cannot be saved: unsaved edits are dropped
	 * without asking, an open dialog (unsaved changes, save progress, an error) is dismissed and the keyboard is hidden.
	 * The text and the file name leave the screen before the close animation; the presenter stops a running save,
	 * deletes the plaintext files and clears what it kept of the text. Finishing means no instance state is saved.
	 * Once the editor is destroyed, a garbage collection is requested for the strings that held the text.
	 */
	private fun closeAfterLock() {
		if (closedByLock) {
			return
		}
		closedByLock = true
		vaultLockWatcher.stop()
		// nothing that names the file or shows its text stays visible while the editor closes
		binding.mtToolbar.toolbar.title = null
		binding.mtToolbar.toolbar.collapseActionView()
		unsavedChangesDialog?.dismiss()
		unsavedChangesDialog = null
		closeDialog()
		(getCurrentFragment(R.id.fragment_container) as? TextEditorFragment)?.clearAfterLock()
		textEditorPresenter.discardAfterLock()
		finish()
	}

	override fun onDestroy() {
		vaultLockWatcher.stop()
		super.onDestroy()
		if (closedByLock) {
			requestCollectionAfterLock()
		}
	}

	private fun textEditorFragment(): TextEditorFragment = getCurrentFragment(R.id.fragment_container) as TextEditorFragment
}
