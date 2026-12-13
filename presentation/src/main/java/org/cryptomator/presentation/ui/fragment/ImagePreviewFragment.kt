package org.cryptomator.presentation.ui.fragment

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.github.panpf.zoomimage.subsampling.ImageSource
import com.github.panpf.zoomimage.view.zoom.OnViewTapListener
import org.cryptomator.presentation.databinding.FragmentImagePreviewBinding
import org.cryptomator.presentation.di.HasComponent
import org.cryptomator.presentation.di.component.ActivityComponent
import org.cryptomator.presentation.model.ImagePreviewFile
import org.cryptomator.presentation.presenter.ImagePreviewPresenter
import org.cryptomator.presentation.ui.imagepreview.ImageInput
import org.cryptomator.presentation.ui.imagepreview.ImagePreviewDecoder
import org.cryptomator.presentation.ui.imagepreview.PixelSize
import org.cryptomator.presentation.ui.imagepreview.SerialDecodeQueue
import org.cryptomator.presentation.ui.imagepreview.VaultImageSource
import org.cryptomator.presentation.ui.imagepreview.ViewerScalesCalculator
import javax.inject.Inject

class ImagePreviewFragment : Fragment() {

	@Inject
	lateinit var presenter: ImagePreviewPresenter

	private var binding: FragmentImagePreviewBinding? = null

	private var imagePreviewFile: ImagePreviewFile? = null

	private var created: Boolean = false
	private var onViewCreatedCalled: Boolean = false

	// with BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT only the visible page is resumed
	private var visiblePage: Boolean = false

	private var decodeTask: SerialDecodeQueue.Task<ImagePreviewDecoder.Preview>? = null
	private var shownBitmap: Bitmap? = null
	private var tileInput: ImageInput? = null
	private var tileSource: VaultImageSource? = null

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
	}

	override fun onPause() {
		super.onPause()
		visiblePage = false
		updateTiles()
	}

	override fun onDestroyView() {
		releaseImage()
		binding = null
		super.onDestroyView()
	}

	fun setupView() {
		binding?.imageView?.onViewTapListener = OnViewTapListener { _, _ -> presenter.onImagePreviewClicked() }
		imagePreviewFile = requireArguments().getParcelable(ARG_IMAGE_PREVIEW_FILE)
		imagePreviewFile?.let { imagePreviewFile ->
			imagePreviewFile.uri?.let { showImage(it) } ?: presenter.onMissingImagePreviewFile(imagePreviewFile)
		}
	}

	fun hideProgressBar() {
		// a decode that is still running keeps the progress in the page
		if (decodeTask == null) {
			binding?.progressBar?.visibility = View.GONE
		}
	}

	private fun showImage(uri: Uri) {
		val binding = binding ?: return
		releaseImage()
		binding.errorMessage.visibility = View.GONE
		binding.progressBar.visibility = View.VISIBLE

		val input = ImageInput(requireContext().applicationContext.contentResolver, uri)
		val metrics = resources.displayMetrics
		val screen = PixelSize(metrics.widthPixels, metrics.heightPixels)
		val decoder = ImagePreviewDecoder()
		decodeTask = SerialDecodeQueue.shared.submit(
			first = visiblePage,
			work = { isCancelled -> decoder.decode(input, screen, isCancelled) },
			release = { it.bitmap.recycle() },
			onResult = { preview ->
				decodeTask = null
				if (preview != null) {
					showPreview(input, preview)
				} else {
					showDecodeError()
				}
			})
	}

	private fun showPreview(input: ImageInput, preview: ImagePreviewDecoder.Preview) {
		val binding = binding ?: run {
			preview.bitmap.recycle()
			return
		}
		// one bitmap pixel = one intrinsic pixel of the drawable, which is what ZoomImage measures the preview in
		preview.bitmap.density = resources.displayMetrics.densityDpi
		binding.imageView.zoomable.setScalesCalculator(ViewerScalesCalculator(preview.original.width, preview.original.height))
		binding.imageView.setImageDrawable(BitmapDrawable(resources, preview.bitmap))
		shownBitmap = preview.bitmap
		tileInput = if (preview.tiles) input else null
		updateTiles()
		binding.progressBar.visibility = View.GONE
	}

	private fun showDecodeError() {
		val binding = binding ?: return
		binding.progressBar.visibility = View.GONE
		binding.errorMessage.visibility = View.VISIBLE
	}

	/**
	 * Only the visible page holds region decoders (each keeps a copy of the encoded image in native memory). Each
	 * time the page becomes visible it gets a new tile source; leaving releases it.
	 */
	private fun updateTiles() {
		val input = if (visiblePage) tileInput else null
		if (input == null) {
			endTiles()
		} else if (tileSource == null) {
			val imageView = binding?.imageView ?: return
			val source = VaultImageSource(input::openStream, input::openDescriptor)
			tileSource = source
			imageView.setSubsamplingImage(source)
		}
	}

	private fun endTiles() {
		val source = tileSource ?: return
		tileSource = null
		binding?.imageView?.setSubsamplingImage(null as ImageSource?)
		source.release()
	}

	private fun releaseImage() {
		decodeTask?.cancel()
		decodeTask = null
		tileInput = null
		endTiles()
		binding?.imageView?.setImageDrawable(null)
		shownBitmap?.recycle()
		shownBitmap = null
	}

	fun showAndUpdateImage(imagePreviewFile: ImagePreviewFile?) {
		this.imagePreviewFile = imagePreviewFile
		imagePreviewFile?.uri?.let { showImage(it) }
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
