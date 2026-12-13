package org.cryptomator.presentation.ui.fragment

import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.github.panpf.zoomimage.subsampling.ImageSource
import com.google.android.material.button.MaterialButton
import com.github.panpf.zoomimage.view.zoom.OnViewTapListener
import kotlinx.coroutines.Job
import org.cryptomator.generator.Unsubscribable
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.FragmentImagePreviewBinding
import org.cryptomator.presentation.di.HasComponent
import org.cryptomator.presentation.di.component.ActivityComponent
import org.cryptomator.presentation.model.ImagePreviewFile
import org.cryptomator.presentation.presenter.ImagePreviewPresenter
import org.cryptomator.presentation.ui.activity.ImagePreviewActivity
import org.cryptomator.presentation.ui.imagepreview.DeviceMemory
import org.cryptomator.presentation.ui.imagepreview.HeavyAction
import org.cryptomator.presentation.ui.imagepreview.HeavyChoice
import org.cryptomator.presentation.ui.imagepreview.HeavyImageRule
import org.cryptomator.presentation.ui.imagepreview.ImageInput
import org.cryptomator.presentation.ui.imagepreview.ImageOutputReadout
import org.cryptomator.presentation.ui.imagepreview.ImagePreviewDecoder
import org.cryptomator.presentation.ui.imagepreview.PageOutput
import org.cryptomator.presentation.ui.imagepreview.PixelSize
import org.cryptomator.presentation.ui.imagepreview.SerialDecodeQueue
import org.cryptomator.presentation.ui.imagepreview.VaultImageSource
import org.cryptomator.presentation.ui.imagepreview.ViewerScalesCalculator
import org.cryptomator.presentation.util.FileSizeHelper
import javax.inject.Inject

class ImagePreviewFragment : Fragment() {

	@Inject
	lateinit var presenter: ImagePreviewPresenter

	@Inject
	lateinit var fileSizeHelper: FileSizeHelper

	private var binding: FragmentImagePreviewBinding? = null

	private var imagePreviewFile: ImagePreviewFile? = null

	// ends this page's download; asked for with the view, so ended with it
	private var download: Unsubscribable? = null

	private var created: Boolean = false
	private var onViewCreatedCalled: Boolean = false

	// with BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT only the visible page is resumed
	private var visiblePage: Boolean = false

	private var decodeTask: SerialDecodeQueue.Task<ImagePreviewDecoder.Preview>? = null
	private var shownBitmap: Bitmap? = null
	private var shownAnimation: Animatable? = null
	private var tileSource: VaultImageSource? = null

	// the output of the shown still image; null for an animation, the heavy-image placeholder, the error and no image
	private var shownOutput: PageOutput? = null

	// debug builds only: the shown image's number and the job that logs its tiles (see ImageOutputReadout)
	private var readoutImage = 0
	private var tileReadout: Job? = null

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		return FragmentImagePreviewBinding.inflate(inflater, container, false).also { binding = it }.root
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		onViewCreatedCalled = true
	}

	override fun onStart() {
		super.onStart()

		if (!created) {
			((activity as HasComponent<*>).component as ActivityComponent)
				.inject(this)
		}

		if (onViewCreatedCalled) {
			setupView()
		}

		created = true
		onViewCreatedCalled = false
	}

	override fun onResume() {
		super.onResume()
		visiblePage = true
		decodeTask?.moveToFront()
		updateTiles()
		updateAnimation()
		updateOutput()
	}

	override fun onPause() {
		super.onPause()
		visiblePage = false
		updateTiles()
		updateAnimation()
		updateOutput()
	}

	/**
	 * A page leaves the pager's window, is rebuilt after a deletion, or goes with the viewer (closed, locked, recreated)
	 * only through here, and its result could only be shown in this view: so its download ends here, and a download
	 * still waiting does not hold up the pages that are still wanted.
	 */
	override fun onDestroyView() {
		download?.unsubscribe()
		download = null
		releaseImage()
		binding = null
		super.onDestroyView()
	}

	fun setupView() {
		binding?.imageView?.onViewTapListener = OnViewTapListener { _, _ -> presenter.onImagePreviewClicked() }
		imagePreviewFile = requireArguments().getParcelable(ARG_IMAGE_PREVIEW_FILE)
		imagePreviewFile?.let { imagePreviewFile ->
			imagePreviewFile.uri?.let { showImage(it) } ?: run { download = presenter.onMissingImagePreviewFile(imagePreviewFile) }
		}
	}

	/**
	 * [choice]: what the person chose on this page's placeholder. Every other decode, the neighbour pages' included,
	 * stops at the placeholder for a heavy image (see [ImagePreviewDecoder.decode]).
	 */
	private fun showImage(uri: Uri, choice: HeavyChoice? = null) {
		val binding = binding ?: return
		releaseImage()
		binding.errorMessage.visibility = View.GONE
		binding.heavyPlaceholder.visibility = View.GONE
		binding.progressBar.visibility = View.VISIBLE

		val context = requireContext().applicationContext
		val input = ImageInput(context.contentResolver, uri)
		// the window's size, close enough to the page's: tiles cover a small difference, the larger box of formats
		// without tiles too
		val metrics = resources.displayMetrics
		val screen = PixelSize(metrics.widthPixels, metrics.heightPixels)
		val activityManager = context.getSystemService(ActivityManager::class.java)
		val memory = {
			val info = ActivityManager.MemoryInfo().also { activityManager.getMemoryInfo(it) }
			DeviceMemory(total = info.totalMem)
		}
		val decoder = ImagePreviewDecoder()
		decodeTask = SerialDecodeQueue.shared.submit(
			first = visiblePage,
			work = { isCancelled -> decoder.decode(input, screen, choice, memory, isCancelled) },
			release = { it.discard() },
			onResult = { preview ->
				decodeTask = null
				if (preview != null) {
					showPreview(uri, input, preview)
				} else {
					showDecodeError()
				}
			})
	}

	private fun showPreview(uri: Uri, input: ImageInput, preview: ImagePreviewDecoder.Preview) {
		val binding = binding ?: run {
			preview.discard()
			return
		}
		binding.imageView.zoomable.setScalesCalculator(ViewerScalesCalculator(preview.original.width, preview.original.height))
		readoutImage = ImageOutputReadout.nextImage()
		when (preview) {
			is ImagePreviewDecoder.Preview.Still -> {
				// one bitmap pixel = one intrinsic pixel of the drawable, which is what ZoomImage measures the preview in
				binding.imageView.setImageDrawable(BitmapDrawable(resources, preview.bitmap).apply { setTargetDensity(preview.bitmap.density) })
				shownBitmap = preview.bitmap
				shownOutput = preview.output
				ImageOutputReadout.shown(readoutImage, preview)
				if (preview.tiles) {
					val source = VaultImageSource(input::openStream, preview.heifOrientation)
					tileSource = source
					updateTiles()
					binding.imageView.setSubsamplingImage(source)
					tileReadout = ImageOutputReadout.watchTiles(readoutImage, binding.imageView, viewLifecycleOwner)
				}
				updateOutput()
			}
			is ImagePreviewDecoder.Preview.Animation -> {
				// its intrinsic size is the image's own size: the buffer source carries no density, so nothing scales it
				binding.imageView.setImageDrawable(preview.drawable)
				shownAnimation = preview.animatable
				ImageOutputReadout.shownWithout(readoutImage, "animation")
				updateAnimation()
			}
			is ImagePreviewDecoder.Preview.Heavy -> {
				ImageOutputReadout.shownWithout(readoutImage, "heavy")
				showHeavyPlaceholder(uri, preview)
			}
		}
		binding.progressBar.visibility = View.GONE
	}

	/**
	 * No picture: even a reduced decode would need the full memory. Its two actions come from
	 * [HeavyImageRule.placeholderActions]; the file size is written as the file browser writes it.
	 */
	private fun showHeavyPlaceholder(uri: Uri, preview: ImagePreviewDecoder.Preview.Heavy) {
		val binding = binding ?: return
		val width = preview.original.width
		val height = preview.original.height
		binding.heavyMessage.setText(if (preview.tooLarge) R.string.screen_image_preview_too_heavy else R.string.screen_image_preview_heavy)
		val fileSize = preview.fileLength.takeIf { it >= 0 }?.let { fileSizeHelper.getFormattedFileSize(it) }
		binding.heavySize.text = if (fileSize != null) {
			getString(R.string.screen_image_preview_heavy_pixels_and_size, width, height, fileSize)
		} else {
			getString(R.string.screen_image_preview_heavy_pixels, width, height)
		}
		val (mainAction, secondAction) = HeavyImageRule.placeholderActions(preview.tooLarge)
		binding.heavyMainAction.offer(mainAction, uri)
		binding.heavySecondAction.offer(secondAction, uri)
		binding.heavyPlaceholder.visibility = View.VISIBLE
	}

	/**
	 * A "show" action hides the placeholder and decodes this page again with the person's choice, behind the usual
	 * loading indicator ([showImage]). "Open in another app" is the viewer's share action, the same handler as the
	 * share icon.
	 */
	private fun MaterialButton.offer(action: HeavyAction, uri: Uri) {
		when (action) {
			HeavyAction.SHOW_COMPRESSED -> {
				setText(R.string.screen_image_preview_heavy_compressed)
				setOnClickListener { showImage(uri, HeavyChoice.COMPRESSED) }
			}
			HeavyAction.SHOW_ORIGINAL -> {
				setText(R.string.screen_image_preview_heavy_original)
				setOnClickListener { showImage(uri, HeavyChoice.ORIGINAL) }
			}
			HeavyAction.OPEN_IN_ANOTHER_APP -> {
				setText(R.string.screen_image_preview_heavy_open_elsewhere)
				setOnClickListener { presenter.onShareImageClicked(uri) }
			}
		}
	}

	/** A still preview's bitmap is freed now; an animation has nothing to free early, it goes with the drawable. */
	private fun ImagePreviewDecoder.Preview.discard() {
		if (this is ImagePreviewDecoder.Preview.Still) {
			bitmap.recycle()
		}
	}

	private fun showDecodeError() {
		val binding = binding ?: return
		readoutImage = ImageOutputReadout.nextImage()
		ImageOutputReadout.shownWithout(readoutImage, "error")
		shownOutput = null
		updateOutput()
		binding.progressBar.visibility = View.GONE
		binding.errorMessage.visibility = View.VISIBLE
	}

	/**
	 * Only the visible page holds region decoders (each keeps a copy of the encoded image in native memory).
	 * Disabling subsampling drops them and keeps the tile source for the next visit; the source is ended while the
	 * page is not visible.
	 */
	private fun updateTiles() {
		val subsampling = binding?.imageView?.subsampling
		if (visiblePage) {
			tileSource?.resume()
			subsampling?.setDisabled(false)
		} else {
			subsampling?.setDisabled(true)
			tileSource?.end()
		}
	}

	/**
	 * The window's colour mode follows the visible page's still image (see [ImagePreviewActivity.onPageOutput]). A page
	 * that is not visible, or shows no still image, lets the window return to the default mode if it was the one the
	 * window followed.
	 */
	private fun updateOutput() {
		val output = shownOutput?.takeIf { visiblePage }
		if (output != null) {
			ImageOutputReadout.visible(readoutImage, output)
		}
		(activity as? ImagePreviewActivity)?.onPageOutput(this, output)
	}

	/**
	 * Only the visible page plays its animation. A page that is hidden, paused or stopped keeps the frame it shows;
	 * started again, the platform plays it from the beginning, with the file's own loop count.
	 */
	private fun updateAnimation() {
		if (visiblePage) {
			shownAnimation?.start()
		} else {
			shownAnimation?.stop()
		}
	}

	private fun releaseImage() {
		decodeTask?.cancel()
		decodeTask = null
		tileReadout?.cancel()
		tileReadout = null
		binding?.imageView?.setSubsamplingImage(null as ImageSource?)
		tileSource?.end()
		tileSource = null
		shownOutput = null
		updateOutput()
		shownAnimation?.stop()
		shownAnimation = null
		binding?.imageView?.setImageDrawable(null)
		shownBitmap?.recycle()
		shownBitmap = null
	}

	/** Called when this page's download has finished; no URI means the download left no copy to show. */
	fun showAndUpdateImage(imagePreviewFile: ImagePreviewFile?) {
		this.imagePreviewFile = imagePreviewFile
		imagePreviewFile?.uri?.let { showImage(it) } ?: showDecodeError()
	}

	fun imagePreviewFile(): ImagePreviewFile? = imagePreviewFile

	companion object {

		private const val ARG_IMAGE_PREVIEW_FILE = "previewFile"

		fun newInstance(imagePreviewFile: ImagePreviewFile): ImagePreviewFragment {
			val args = Bundle()
			args.putParcelable(ARG_IMAGE_PREVIEW_FILE, imagePreviewFile)
			val fragment = ImagePreviewFragment()
			fragment.arguments = args
			return fragment
		}
	}

}
