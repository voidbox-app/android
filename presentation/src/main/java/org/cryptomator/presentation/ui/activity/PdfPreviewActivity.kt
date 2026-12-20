package org.cryptomator.presentation.ui.activity

import androidx.viewpager2.widget.ViewPager2
import org.cryptomator.generator.Activity
import org.cryptomator.generator.InjectIntent
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.ActivityPdfPreviewBinding
import org.cryptomator.presentation.intent.PdfPreviewIntent
import org.cryptomator.presentation.logging.forLog
import org.cryptomator.presentation.presenter.PdfPreviewPresenter
import org.cryptomator.presentation.ui.activity.view.PdfPreviewView
import org.cryptomator.presentation.ui.adapter.PdfPagesAdapter
import org.cryptomator.presentation.util.PdfPages
import org.cryptomator.presentation.util.VaultLockWatcher
import org.cryptomator.presentation.util.requestCollectionAfterLock
import javax.inject.Inject
import timber.log.Timber

/** In-app PDF viewer on the platform renderer: pages swipe horizontally and zoom like photos. */
@Activity
class PdfPreviewActivity : BaseActivity<ActivityPdfPreviewBinding>(ActivityPdfPreviewBinding::inflate), PdfPreviewView {

	@Inject
	lateinit var presenter: PdfPreviewPresenter

	@InjectIntent
	lateinit var pdfPreviewIntent: PdfPreviewIntent

	@Inject
	lateinit var vaultLockWatcher: VaultLockWatcher

	private var pages: PdfPages? = null
	private var closedByLock = false

	override fun setupView() {
		val file = pdfPreviewIntent.pdfFile()
		binding.mtToolbar.toolbar.title = file.name
		setSupportActionBar(binding.mtToolbar.toolbar)
		supportActionBar?.setDisplayHomeAsUpEnabled(true)
		vaultLockWatcher.start(file) { closeAfterLock() }
		// no announcement comes for a lock that happened before, e.g. a viewer restored after process death while
		// another vault is unlocked; checked before the decrypted copy is opened
		if (vaultLockWatcher.isVaultLocked(file)) {
			closeAfterLock()
			return
		}
		val pdfPages = try {
			presenter.openPages(file)
		} catch (e: Exception) {
			// a password-protected or damaged file; the platform renderer reports both as exceptions
			Timber.tag("PdfPreview").e(e, "Could not open %s", file.forLog())
			showError(getString(R.string.screen_pdf_preview_error))
			finish()
			return
		}
		pages = pdfPages
		binding.pager.adapter = PdfPagesAdapter(pdfPages)
		binding.pager.offscreenPageLimit = 1
		binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
			override fun onPageSelected(position: Int) {
				showPageNumber(position)
			}
		})
		showPageNumber(0)
	}

	private fun showPageNumber(position: Int) {
		binding.mtToolbar.toolbar.subtitle = getString(R.string.screen_pdf_preview_page, position + 1, pages?.pageCount ?: 0)
	}

	override fun onSupportNavigateUp(): Boolean {
		finish()
		return true
	}

	override fun vaultExpectedToBeUnlocked() {
		closeAfterLock()
	}

	/**
	 * The PDF's vault is locked. Detaching the adapter clears every page view now (PdfPagesAdapter.onViewRecycled), then
	 * closing the pages recycles their bitmaps and closes the renderer, instead of when the finished activity is
	 * destroyed. The decrypted copy is deleted in onDestroy as on every close.
	 */
	private fun closeAfterLock() {
		if (closedByLock) {
			return
		}
		closedByLock = true
		vaultLockWatcher.stop()
		// the file's name and page count do not stay visible while the viewer closes
		binding.mtToolbar.toolbar.apply { title = null; subtitle = null }
		binding.pager.adapter = null
		pages?.close()
		pages = null
		finish()
	}

	override fun onDestroy() {
		vaultLockWatcher.stop()
		// the views let go of the page bitmaps before closing the pages recycles them
		binding.pager.adapter = null
		pages?.close()
		pages = null
		if (isFinishing) {
			presenter.deleteDecryptedCopy(pdfPreviewIntent.pdfFile())
		}
		super.onDestroy()
		if (closedByLock) {
			requestCollectionAfterLock()
		}
	}
}
