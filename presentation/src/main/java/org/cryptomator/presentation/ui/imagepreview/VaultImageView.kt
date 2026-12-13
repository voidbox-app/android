package org.cryptomator.presentation.ui.imagepreview

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.AttributeSet
import com.github.panpf.zoomimage.ZoomImageView
import com.github.panpf.zoomimage.subsampling.ImageSource
import com.github.panpf.zoomimage.util.Logger
import okio.Source
import okio.source
import java.io.InputStream
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The zoomable image of one viewer page. ZoomImage logs to logcat by default, with the image source's key in its
 * messages; here its logger is silent from construction on. No scroll bars (the old viewer had none) and no tile
 * cache. HEIF-family images get tiles from [HeifRegionDecoder], all others from ZoomImage's own decoder.
 */
class VaultImageView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null, defStyle: Int = 0) : ZoomImageView(context, attrs, defStyle) {

	init {
		scrollBar = null
		subsampling.setDisabledTileImageCache(true)
		subsampling.setRegionDecoders(listOf(HeifRegionDecoder.Factory()))
	}

	// called from ZoomImageView's constructor, before this class is initialized
	override fun newLogger(): Logger = silentViewerLogger()
}

internal fun silentViewerLogger(): Logger = Logger(tag = "VaultImageView", level = Logger.Level.Assert, pipeline = SilentLogPipeline)

internal object SilentLogPipeline : Logger.Pipeline {

	override fun log(level: Logger.Level, tag: String, msg: String, tr: Throwable?) {
	}

	override fun flush() {
	}

	override fun toString(): String = "SilentLogPipeline"
}

/**
 * The only way a vault image reaches ZoomImage's tiles. ZoomImage's own sources put the URI or path into `key` and
 * `toString()`, which end up in its log lines and exception texts; this one names a counter only.
 *
 * One source serves one stretch of a page being visible. [release] ends it: whatever [HeifRegionDecoder]s are still
 * open for it (also one ZoomImage dropped while building it) are closed off the main thread, and any decoder that
 * starts after that closes at once.
 */
internal class VaultImageSource(
	private val open: () -> InputStream,
	private val descriptor: () -> ParcelFileDescriptor = { throw UnsupportedOperationException() },
	private val closer: Executor = releaseExecutor,
) : ImageSource {

	override val key: String = "image-${counter.incrementAndGet()}"

	val openDecoders = OpenDecoders()

	override fun openSource(): Source = open().source()

	fun openDescriptor(): ParcelFileDescriptor = descriptor()

	fun release() {
		val left = openDecoders.end()
		if (left.isNotEmpty()) {
			closer.execute { left.forEach { it.closeSilently() } }
		}
	}

	override fun toString(): String = "VaultImageSource($key)"

	private companion object {

		val counter = AtomicInteger()

		val releaseExecutor: Executor by lazy {
			ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, LinkedBlockingQueue()) { runnable -> Thread(runnable, "image-tiles-release") }.apply {
				allowCoreThreadTimeOut(true)
			}
		}
	}
}

/** The decoders open for one [VaultImageSource]. After [end] nothing can be added. */
internal class OpenDecoders {

	private val lock = Any()
	private var ended = false
	private val open = LinkedHashSet<AutoCloseable>()

	/** False when the source has been released; the caller then must not open anything. */
	fun add(decoder: AutoCloseable): Boolean = synchronized(lock) {
		if (!ended) {
			open.add(decoder)
		}
		!ended
	}

	fun remove(decoder: AutoCloseable) {
		synchronized(lock) {
			open.remove(decoder)
		}
	}

	/** Ends the source and hands back what is still open, for the caller to close. */
	fun end(): List<AutoCloseable> = synchronized(lock) {
		ended = true
		open.toList().also { open.clear() }
	}

	val size: Int
		get() = synchronized(lock) { open.size }
}

internal fun AutoCloseable.closeSilently() {
	try {
		close()
	} catch (e: Exception) {
		// nothing to do: it is dropped either way
	}
}
