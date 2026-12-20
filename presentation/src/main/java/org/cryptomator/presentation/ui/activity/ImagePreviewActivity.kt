package org.cryptomator.presentation.ui.activity

import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.view.View.GONE
import android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
import android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
import android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
import android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
import android.view.View.VISIBLE
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.FragmentStatePagerAdapter
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager
import org.cryptomator.generator.Activity
import org.cryptomator.generator.InjectIntent
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.ActivityImagePreviewBinding
import org.cryptomator.presentation.intent.ImagePreviewIntent
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.CloudNodeModel
import org.cryptomator.presentation.model.ImagePreviewFile
import org.cryptomator.presentation.presenter.ImagePreviewPresenter
import org.cryptomator.presentation.ui.activity.view.ImagePreviewView
import org.cryptomator.presentation.ui.dialog.ConfirmDeleteCloudNodeDialog
import org.cryptomator.presentation.ui.fragment.ImagePreviewFragment
import org.cryptomator.presentation.ui.imagepreview.ImageOutputReadout
import org.cryptomator.presentation.ui.imagepreview.OutputMode
import org.cryptomator.presentation.ui.imagepreview.PageOutput
import org.cryptomator.presentation.util.FileUtil
import org.cryptomator.presentation.util.ImagePreviewLists
import org.cryptomator.presentation.util.VaultLockWatcher
import org.cryptomator.presentation.util.requestCollectionAfterLock
import javax.inject.Inject

@Activity(debugModeStrip = false)
class ImagePreviewActivity : BaseActivity<ActivityImagePreviewBinding>(ActivityImagePreviewBinding::inflate), ImagePreviewView, ConfirmDeleteCloudNodeDialog.Callback {

	@Inject
	lateinit var presenter: ImagePreviewPresenter

	@InjectIntent
	lateinit var imagePreviewIntent: ImagePreviewIntent

	@Inject
	lateinit var vaultLockWatcher: VaultLockWatcher

	@Inject
	lateinit var fileUtil: FileUtil

	@Inject
	lateinit var imagePreviewLists: ImagePreviewLists

	private var closedByLock = false

	// the page whose output the window's colour mode follows; null while the window is in the default mode
	private var outputPage: ImagePreviewFragment? = null

	// the files of the viewer's list, for deleting their decrypted copies when the vault is locked
	private var listedFiles: List<CloudFileModel> = emptyList()

	private lateinit var imagePreviewSliderAdapter: ImagePreviewSliderAdapter

	lateinit var imagePreviewFiles: ArrayList<ImagePreviewFile>

	// read from the pages, not the list: see ImagePreviewPresenter.shownImageUri
	private val currentImageUri: Uri?
		get() = presenter.shownImageUri(
			imagePreviewFiles[imagePreviewSliderAdapter.getIndex(binding.viewPager.currentItem)].cloudFileModel,
			supportFragmentManager.fragments.filterIsInstance<ImagePreviewFragment>().map { it.imagePreviewFile() })

	private val pageChangeListener = object : ViewPager.SimpleOnPageChangeListener() {

		override fun onPageSelected(position: Int) {
			onImageChanged(position)
		}
	}

	override fun setupView() {
		// the list lives only in memory: after process death, or after its vault was locked while this viewer was
		// being recreated, there is none, and the viewer closes before any page starts
		val imagePreviewFileStore = imagePreviewLists.get(imagePreviewIntent.imageListKey()) ?: run {
			closeAfterLock()
			return
		}

		val index = imagePreviewFileStore.index
		listedFiles = imagePreviewFileStore.cloudFileModels
		// the images come from the file browser's list: one folder's listing of one vault, filtered by a search if one is on
		val openedFile = listedFiles[index]
		vaultLockWatcher.start(openedFile) { closeAfterLock() }
		// no announcement comes for a lock before the watcher started that left the list in place: one on another
		// thread just before the file browser put the list in, or one while the service was not bound and removed
		// nothing; checked before any page starts and before the opened file's copy is looked up
		if (vaultLockWatcher.isVaultLocked(openedFile)) {
			closeAfterLock()
			return
		}
		imagePreviewFiles = presenter.getImagePreviewFiles(imagePreviewFileStore, index)

		binding.deleteImage.setOnClickListener {
			presenter.onDeleteImageClicked(imagePreviewFiles[imagePreviewSliderAdapter.getIndex(binding.viewPager.currentItem)])
		}
		binding.exportImage.setOnClickListener {
			currentImageUri?.let { presenter.exportImageToUserSelectedLocation(it) }
		}
		binding.shareImage.setOnClickListener {
			currentImageUri?.let { presenter.onShareImageClicked(it) }
		}

		val position = setupViewPager(index)
		setupToolbar(position)
		setupStatusBar()
		toggleFullScreen()
		attachSystemUiVisibilityChangeListener()
	}

	/**
	 * Returns the page shown first. After a screen rotation the pager restores its own page later; until then the
	 * opened image is shown, or the next one if it was deleted.
	 */
	private fun setupViewPager(index: Int): Int {
		imagePreviewSliderAdapter = ImagePreviewSliderAdapter(supportFragmentManager)
		val position = presenter.pageIndexes.indexOfFirst { it >= index }.let { if (it < 0) presenter.pageIndexes.lastIndex else it }
		binding.viewPager.adapter = imagePreviewSliderAdapter
		binding.viewPager.currentItem = position
		binding.viewPager.addOnPageChangeListener(pageChangeListener)
		binding.viewPager.pageMargin = 50
		return position
	}

	override fun onWindowFocusChanged(hasFocus: Boolean) {
		super.onWindowFocusChanged(hasFocus)
		if (hasFocus) {
			hideStatusBar()
		}
	}

	private fun setupStatusBar() {
		window.statusBarColor = ContextCompat.getColor(this, R.color.colorBlack)
	}

	private fun setupToolbar(index: Int) {
		updateTitle(index)
		setSupportActionBar(binding.toolbar)

		supportActionBar?.setDisplayHomeAsUpEnabled(true)
		supportActionBar?.setHomeAsUpIndicator(R.drawable.ic_clear)
	}

	private fun updateTitle(position: Int) {
		binding.toolbar.title = imagePreviewFiles[imagePreviewSliderAdapter.getIndex(position)].cloudFileModel.name
	}

	override fun onMenuItemSelected(itemId: Int): Boolean = when (itemId) {
		android.R.id.home -> {
			// finish this activity and does not call the onCreate method of the parent activity
			finish()
			true
		}
		else -> super.onMenuItemSelected(itemId)
	}

	private fun attachSystemUiVisibilityChangeListener() {
		window.decorView.setOnSystemUiVisibilityChangeListener { flags ->
			val visible = flags and SYSTEM_UI_FLAG_HIDE_NAVIGATION == 0
			setControlViewVisibility(if (visible) VISIBLE else GONE)
		}
	}

	/**
	 * Show or hide full screen.
	 */
	private fun toggleFullScreen() {
		var newUiOptions = window.decorView.systemUiVisibility
		newUiOptions = newUiOptions or SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
		newUiOptions = newUiOptions xor SYSTEM_UI_FLAG_FULLSCREEN
		newUiOptions = newUiOptions xor SYSTEM_UI_FLAG_IMMERSIVE_STICKY

		window.decorView.systemUiVisibility = newUiOptions
	}

	private fun hideStatusBar() {
		var newUiOptions = window.decorView.systemUiVisibility
		newUiOptions = newUiOptions or SYSTEM_UI_FLAG_FULLSCREEN

		window.decorView.systemUiVisibility = newUiOptions
	}

	override fun hideSystemUi() {
		toggleNavigationBar()
		hideToolbar()
	}

	/**
	 * Show or hide navigation bar.
	 */
	private fun toggleNavigationBar() {
		var newUiOptions = window.decorView.systemUiVisibility

		newUiOptions = newUiOptions xor SYSTEM_UI_FLAG_HIDE_NAVIGATION

		window.decorView.systemUiVisibility = newUiOptions
	}

	override fun showSystemUi() {
		toggleNavigationBar()
		showToolbar()
	}

	override fun showImagePreview(imagePreviewFile: ImagePreviewFile) {
		fragmentFor(imagePreviewFile)?.showAndUpdateImage(imagePreviewFile)
	}

	private fun fragmentFor(imagePreviewFile: ImagePreviewFile): ImagePreviewFragment? {
		return supportFragmentManager.fragments
			.filterIsInstance<ImagePreviewFragment>()
			.firstOrNull { it.imagePreviewFile() == imagePreviewFile }
	}

	override fun vaultExpectedToBeUnlocked() {
		closeAfterLock()
	}

	/**
	 * The vault of the shown images is locked. Every page fragment is removed at once, the visible page and the
	 * neighbours the pager had prepared, so each runs its own release (ImagePreviewFragment.onDestroyView) now instead
	 * of when the finished activity is destroyed. Detaching the adapter removes the pages the pager holds and keeps it
	 * from creating new ones; pages restored after process death that the pager has not taken up yet are removed
	 * directly. The viewer then deletes the decrypted copies of its list and finishes; once it is destroyed, a garbage
	 * collection is requested for what only a collection frees. It also closes a viewer that finds no list in
	 * [setupView] (after process death): pages the system restored are removed before any starts, and with no list
	 * there are no copies to delete.
	 */
	private fun closeAfterLock() {
		if (closedByLock) {
			return
		}
		closedByLock = true
		vaultLockWatcher.stop()
		// nothing that names the file stays visible while the viewer closes: the title and the delete confirmation
		binding.toolbar.title = null
		closeDialog()
		binding.viewPager.adapter = null
		val pages = supportFragmentManager.fragments.filterIsInstance<ImagePreviewFragment>()
		if (pages.isNotEmpty()) {
			supportFragmentManager.beginTransaction().apply { pages.forEach { remove(it) } }.commitNowAllowingStateLoss()
		}
		deleteDecryptedCopies()
		finish()
	}

	/**
	 * The app empties the decrypted folder only when the last vault is locked; with another vault still unlocked, the
	 * copies of this vault's images would stay. Copies are named by file name only, so a same-named copy of another
	 * vault's file goes too; that one is downloaded again when needed.
	 */
	private fun deleteDecryptedCopies() {
		listedFiles.forEach { fileUtil.fileFor(it).delete() }
	}

	override fun onDestroy() {
		vaultLockWatcher.stop()
		// a viewer recreated after a rotation reads its list again; a finished one no longer needs it
		if (isFinishing) {
			imagePreviewLists.remove(imagePreviewIntent.imageListKey())
		}
		super.onDestroy()
		if (closedByLock) {
			requestCollectionAfterLock()
		}
	}

	override fun onDeleteCloudNodeConfirmed(nodes: List<CloudNodeModel<*>>) {
		presenter.onDeleteImageConfirmed(imagePreviewFiles[imagePreviewSliderAdapter.getIndex(binding.viewPager.currentItem)], binding.viewPager.currentItem)
	}

	override fun onImageDeleted(index: Int) {
		imagePreviewSliderAdapter.deletePage(index)

		presenter.pageIndexes.size.let {
			when {
				it == 0 -> {
					showMessage(getString(R.string.dialog_no_more_images_to_display))
					finish()
				}
				it > index -> updateTitle(index)
				it <= index -> updateTitle(index - 1)
			}
		}
	}

	/**
	 * The window's colour mode follows the visible page: [page] reports its [output] while it is the resumed page with a
	 * still image, and null when it is paused, released, or shows an animation, the heavy-image placeholder or the
	 * error. A null returns the window to the default mode only from the page the window follows, since the pager may
	 * resume the next page before it pauses the last. Leaving, pausing or closing the viewer pauses its page, so the
	 * window is in the default mode whenever the viewer is not in front.
	 */
	internal fun onPageOutput(page: ImagePreviewFragment, output: PageOutput?) {
		if (output != null) {
			outputPage = page
			applyWindowMode(output.windowMode(hdrAvailable()))
		} else if (outputPage === page) {
			outputPage = null
			applyWindowMode(OutputMode.ORDINARY)
		}
	}

	/** Whether the display can show HDR above SDR white, the platform's own condition for an HDR window. */
	private fun hdrAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && display?.isHdrSdrRatioAvailable == true

	/**
	 * The platform's per-window colour mode, never set in the manifest: an HDR or wide colour window costs memory, GPU
	 * work and, in HDR, battery, so it is asked for only while a page needs it.
	 */
	private fun applyWindowMode(mode: OutputMode) {
		val colorMode = when (mode) {
			OutputMode.ORDINARY -> ActivityInfo.COLOR_MODE_DEFAULT
			OutputMode.WIDE_COLOR -> ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
			OutputMode.HDR -> ActivityInfo.COLOR_MODE_HDR
		}
		if (window.colorMode != colorMode) {
			window.colorMode = colorMode
			ImageOutputReadout.window(mode, window, resources.configuration, hdrAvailable())
		}
	}

	private fun setControlViewVisibility(visibility: Int) {
		binding.controlView.visibility = visibility
	}

	private fun onImageChanged(position: Int) {
		updateTitle(position)
	}

	private fun hideToolbar() {
		supportActionBar?.hide()
	}

	private fun showToolbar() {
		supportActionBar?.show()
	}

	inner class ImagePreviewSliderAdapter(fm: FragmentManager) : FragmentStatePagerAdapter(fm, BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT) {

		init {
			presenter.initPageIndexes(imagePreviewFiles.size)
		}

		override fun getItem(position: Int): Fragment {
			return ImagePreviewFragment.newInstance(imagePreviewFiles[presenter.pageIndexes[position]])
		}

		override fun getCount(): Int = presenter.pageIndexes.size

		// This is called when notifyDataSetChanged() is called
		override fun getItemPosition(`object`: Any): Int {
			// refresh all fragments when data set changed
			return PagerAdapter.POSITION_NONE
		}

		// Delete a page at a `position`
		fun deletePage(position: Int) {
			// Remove the corresponding item in the data set
			presenter.deletePage(position)
			// Notify the adapter that the data set is changed
			notifyDataSetChanged()
		}

		fun getIndex(position: Int): Int {
			return presenter.pageIndexes[position]
		}

		/**
		 * Workaround, kept minimal: FragmentStatePagerAdapter keeps a saved state for every page the person has left
		 * and puts all of them, under the key "states", into the pager's saved state. Each holds the page's arguments
		 * (its file's name, path and vault), so the state handed to the system on stop grows with every page visited
		 * until it passes the binder limit and the app dies. The adapter has no setting for this, and ViewPager2's
		 * FragmentStateAdapter keeps the same per-page states in a final saveState. Those states give a page back
		 * nothing it shows: a page's views save only small state nobody sees, no zoom or position, and the page reads
		 * its image again. Only the references to the live pages stay, which the pager needs to take back the pages the
		 * fragment manager restores.
		 */
		override fun saveState(): Parcelable? {
			return (super.saveState() as Bundle?)?.apply { remove(LEFT_PAGES_STATE_KEY) }
		}
	}

	private companion object {

		// FragmentStatePagerAdapter's key for the saved states of the pages left
		const val LEFT_PAGES_STATE_KEY = "states"
	}

}
