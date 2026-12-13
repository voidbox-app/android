package org.cryptomator.presentation.ui.imagepreview

import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.view.Window
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.github.panpf.zoomimage.ZoomImageView
import com.github.panpf.zoomimage.subsampling.BitmapTileImage
import com.github.panpf.zoomimage.subsampling.TileState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.cryptomator.presentation.BuildConfig
import java.util.concurrent.atomic.AtomicInteger

/**
 * Debug builds only: debug-level log lines under [TAG] that show testers, per shown image, which output [OutputModeRule]
 * chose, what the preview bitmap and the decoded tiles carry, and which colour mode the window was given, so that this
 * can be checked on devices without an HDR screen. An image is named by a counter ("image=N"); no line names a file.
 * In a release build every function returns at once and nothing is logged.
 */
internal object ImageOutputReadout {

	const val TAG = "ImageOutput"

	private val counter = AtomicInteger()

	/** The number the lines of the next shown image carry; 0 in a release build. */
	fun nextImage(): Int = if (BuildConfig.DEBUG) counter.incrementAndGet() else 0

	fun shown(image: Int, preview: ImagePreviewDecoder.Preview.Still) {
		if (!BuildConfig.DEBUG) {
			return
		}
		Log.d(TAG, "image=$image shown rule=${preview.output.mode} api=${Build.VERSION.SDK_INT} preview=${describe(preview.bitmap)} tiles=${yesNo(preview.tiles)} tileTurn=${preview.tileTurn ?: "-"}")
	}

	/** An image shown without a still preview: an animation, the heavy-image placeholder, or the error. */
	fun shownWithout(image: Int, kind: String) {
		if (!BuildConfig.DEBUG) {
			return
		}
		Log.d(TAG, "image=$image shown rule=${OutputMode.ORDINARY} kind=$kind")
	}

	/** The image is on the visible page, which asks the window for its output. */
	fun visible(image: Int, output: PageOutput) {
		if (!BuildConfig.DEBUG) {
			return
		}
		Log.d(TAG, "image=$image visible rule=${output.mode}")
	}

	/** The window's colour mode was changed to [mode]; what the screen and the platform report with it. */
	fun window(mode: OutputMode, window: Window, configuration: Configuration, hdrAvailable: Boolean) {
		if (!BuildConfig.DEBUG) {
			return
		}
		val wideGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) yesNo(window.isWideColorGamut) else "-"
		Log.d(TAG, "window colorMode=$mode hdrAvailable=${yesNo(hdrAvailable)} screenHdr=${yesNo(configuration.isScreenHdr)} screenWide=${yesNo(configuration.isScreenWideColorGamut)} wideGranted=$wideGranted")
	}

	/**
	 * Follows the loaded tiles of [view] until the returned job is cancelled or [owner] is destroyed, and logs what they
	 * carry whenever that changes. Null in a release build. Tiles are set and freed on the main thread, where this
	 * collects, so a tile checked here as not freed is not freed while it is read.
	 */
	fun watchTiles(image: Int, view: ZoomImageView, owner: LifecycleOwner): Job? {
		if (!BuildConfig.DEBUG) {
			return null
		}
		return owner.lifecycleScope.launch {
			var last: String? = null
			view.subsampling.foregroundTilesState.collect { tiles ->
				val bitmaps = tiles.filter { it.state == TileState.STATE_LOADED }
					.mapNotNull { (it.tileImage as? BitmapTileImage)?.bitmap?.takeUnless(Bitmap::isRecycled) }
				if (bitmaps.isEmpty()) {
					return@collect
				}
				val colorSpaces = bitmaps.map { "\"${it.colorSpace?.name}\"" }.distinct().joinToString("|")
				val configs = bitmaps.map { it.config }.distinct().joinToString("|")
				val line = "image=$image tiles loaded=${bitmaps.size} gainmap=${bitmaps.count { it.hasGainmapCompat() }} " +
						"wideGamut=${bitmaps.count { it.colorSpace.isWideGamutForOutput() }} colorSpace=$colorSpaces config=$configs"
				if (line != last) {
					last = line
					Log.d(TAG, line)
				}
			}
		}
	}

	private fun describe(bitmap: Bitmap): String {
		if (bitmap.isRecycled) {
			return "recycled"
		}
		val gainmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && bitmap.hasGainmap()) {
			bitmap.gainmap?.gainmapContents?.let { "yes(${it.width}x${it.height},${it.config})" } ?: "yes"
		} else {
			"no"
		}
		return "${bitmap.width}x${bitmap.height} config=${bitmap.config} gainmap=$gainmap colorSpace=\"${bitmap.colorSpace?.name}\" wideGamut=${yesNo(bitmap.colorSpace.isWideGamutForOutput())}"
	}

	private fun yesNo(value: Boolean): String = if (value) "yes" else "no"
}
