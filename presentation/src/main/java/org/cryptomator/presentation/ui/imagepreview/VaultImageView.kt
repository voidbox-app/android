package org.cryptomator.presentation.ui.imagepreview

import android.content.Context
import android.util.AttributeSet
import com.github.panpf.zoomimage.ZoomImageView
import com.github.panpf.zoomimage.subsampling.ImageSource
import com.github.panpf.zoomimage.util.Logger
import okio.Source
import okio.source
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * The zoomable image of one viewer page. ZoomImage logs to logcat by default, with the image source's key in its
 * messages; here its logger is silent from construction on. No scroll bars (the old viewer had none) and no tile
 * cache. HEIF images get tiles from [HeifRegionDecoder], all others from ZoomImage's own decoder. The PDF
 * viewer shows its page bitmaps in it without tiles: with no subsampling image set, the tile setup stays unused.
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
 * Workaround for one gap in ZoomImage 1.7.0 (panpf/zoomimage#130): when tiles are switched off while a region decoder
 * is still being built, ZoomImage cancels the job and drops the finished decoder without closing it, with its open
 * stream on the decrypted file. So the page [end]s the source when it is left: every content stream still open is
 * closed, and opening fails until the page [resume]s it. A stream in the middle of a read is not closed from outside:
 * its reader gets the end of the stream and the stream is closed on the reader's thread when that read returns. No
 * exception reaches a reader on this path, the raw stream is never closed under a running read, and the okio buffers
 * above it are only ever touched by their reader.
 */
internal class VaultImageSource(private val open: () -> InputStream, val heifOrientation: Int?) : ImageSource {

	override val key: String = "image-${counter.incrementAndGet()}"

	private val lock = Any()
	private val openStreams = HashSet<TrackedStream>()
	private var ended = false

	override fun openSource(): Source {
		synchronized(lock) {
			if (ended) {
				throw IOException()
			}
		}
		val stream = TrackedStream(open())
		val refused = synchronized(lock) {
			if (!ended) {
				openStreams.add(stream)
			}
			ended
		}
		if (refused) {
			stream.cut()
			throw IOException()
		}
		return stream.source()
	}

	/**
	 * The page is left: open streams end, new ones are refused.
	 * Call it only after ZoomImage has let go of this source (the fragment switches the tiles off first): a stream
	 * cut in the middle of a read gives its reader the end of the stream, which a decoder still in use would take as
	 * the end of the file.
	 */
	fun end() {
		val streams = synchronized(lock) {
			ended = true
			openStreams.toList().also { openStreams.clear() }
		}
		streams.forEach { it.cut() }
	}

	/** The page is visible again. */
	fun resume() {
		synchronized(lock) {
			ended = false
		}
	}

	override fun toString(): String = "VaultImageSource($key)"

	/** One content stream; [reading], [cut] and [closed] are guarded by the source's lock. */
	private inner class TrackedStream(private val raw: InputStream) : InputStream() {

		private var reading = 0
		private var cut = false
		private var closed = false

		override fun read(): Int {
			val byte = ByteArray(1)
			return if (read(byte, 0, 1) == 1) byte[0].toInt() and 0xFF else -1
		}

		override fun read(b: ByteArray, off: Int, len: Int): Int {
			synchronized(lock) {
				if (cut || closed) {
					return -1
				}
				reading++
			}
			try {
				return raw.read(b, off, len)
			} finally {
				val closeNow = synchronized(lock) {
					reading--
					takeClose(cut && reading == 0)
				}
				if (closeNow) {
					raw.closeSilently()
				}
			}
		}

		/** Ends the stream; it is closed now if no read is running, else by the reader when its read returns. */
		fun cut() {
			val closeNow = synchronized(lock) {
				cut = true
				takeClose(reading == 0)
			}
			if (closeNow) {
				raw.closeSilently()
			}
		}

		override fun close() {
			val closeNow = synchronized(lock) {
				openStreams.remove(this)
				cut = true
				takeClose(reading == 0)
			}
			// silent: ZoomImage closes decoders on a coroutine without a handler and rethrows unchecked exceptions
			// of a close, so one from the provider's stream would end the process
			if (closeNow) {
				raw.closeSilently()
			}
		}

		/** Called under the lock: true for exactly one caller, the one that closes the raw stream. */
		private fun takeClose(allowed: Boolean): Boolean {
			if (!allowed || closed) {
				return false
			}
			closed = true
			return true
		}
	}

	private companion object {

		val counter = AtomicInteger()
	}
}

internal fun AutoCloseable.closeSilently() {
	try {
		close()
	} catch (e: Exception) {
		// nothing to do: it is dropped either way
	}
}
