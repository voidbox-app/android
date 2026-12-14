package org.cryptomator.presentation.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.LruCache
import org.cryptomator.data.cloud.crypto.CryptoCloud
import org.cryptomator.data.cloud.crypto.Cryptors
import org.cryptomator.data.cloud.crypto.ThumbnailStorage
import org.cryptomator.domain.Vault
import org.cryptomator.presentation.model.CloudFileModel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import timber.log.Timber

/**
 * Thumbnails of vault images. Decoded bitmaps stay in memory while their vault is unlocked. On
 * disk, inside the app's cache directory, they are stored with the vault's file encryption, under
 * names made with the vault's file name encryption, so they can only be found and read while that
 * vault is unlocked: locking the vault makes the stored thumbnails as unreadable as the vault itself.
 */
@Singleton
class ThumbnailCache @Inject constructor(context: Context, cryptors: Cryptors) {

	// an eighth of the heap: in a 256 MB heap about 40 grid (384 × 512 px) or 160 list (192 × 256 px) thumbnails
	private val memory = object : LruCache<String, Bitmap>(((Runtime.getRuntime().maxMemory() / 8).toInt()).coerceAtLeast(4 * 1024 * 1024)) {
		override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
	}
	private val directory = File(context.cacheDir, "vault-thumbnails")
	private val storage = ThumbnailStorage(cryptors)
	private val knownVaults = ConcurrentHashMap<Long, Vault>()

	/** The vault a file belongs to, or null for files outside a vault (those get no thumbnails). */
	fun vaultOf(file: CloudFileModel): Vault? = (file.toCloudNode().cloud as? CryptoCloud)?.vault

	/** Memory only; safe on the main thread. */
	fun peek(file: CloudFileModel, size: ThumbnailSize): Bitmap? {
		val vault = vaultOf(file) ?: return null
		return memory.get(key(vault, file, size))
	}

	/** Memory, then the stored copy on disk, readable only while the vault is unlocked. Call off the main thread. */
	fun get(file: CloudFileModel, size: ThumbnailSize): Bitmap? {
		val vault = vaultOf(file) ?: return null
		val key = key(vault, file, size)
		memory.get(key)?.let { return it }
		val stored = storedFile(vault, file, size) ?: return null
		if (!stored.exists()) {
			return null
		}
		val jpeg = storage.read(vault, stored) ?: return null
		return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.takeIf { remember(vault, key, it) }
	}

	/** Decodes a downloaded image into a thumbnail and stores it; null when the data is not an image. Call off the main thread. */
	fun decodeAndStore(file: CloudFileModel, image: ByteArray, size: ThumbnailSize): Bitmap? {
		val vault = vaultOf(file) ?: return null
		val thumbnail = decode(image, size.px)?.let { shrink(it, size.px) } ?: return null
		if (!remember(vault, key(vault, file, size), thumbnail)) {
			return null
		}
		writeToDisk(vault, file, size, thumbnail)
		return thumbnail
	}

	/** Stores a decoded picture, such as a video frame. Call off the main thread. */
	fun store(file: CloudFileModel, picture: Bitmap, size: ThumbnailSize): Bitmap? {
		val vault = vaultOf(file) ?: return null
		val thumbnail = shrink(picture, size.px)
		if (!remember(vault, key(vault, file, size), thumbnail)) {
			return null
		}
		writeToDisk(vault, file, size, thumbnail)
		return thumbnail
	}

	private fun writeToDisk(vault: Vault, file: CloudFileModel, size: ThumbnailSize, thumbnail: Bitmap) {
		try {
			val target = storedFile(vault, file, size) ?: return
			target.parentFile?.mkdirs()
			val jpeg = ByteArrayOutputStream().also { thumbnail.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
			storage.write(vault, target, jpeg)
		} catch (e: Exception) {
			Timber.tag("Thumbnails").w(e, "Could not store thumbnail")
		}
	}

	private fun shrink(picture: Bitmap, px: Int): Bitmap {
		val scale = px.toFloat() / minOf(picture.width, picture.height)
		if (scale >= 1f) {
			return picture
		}
		return Bitmap.createScaledBitmap(picture, (picture.width * scale).roundToInt().coerceAtLeast(1), (picture.height * scale).roundToInt().coerceAtLeast(1), true)
	}

	/** Forgets every decoded bitmap; the stored files stay for the next unlock. */
	fun clearMemory() {
		memory.evictAll()
	}

	/** Drops the decoded bitmaps of vaults that are no longer unlocked. */
	fun evictLockedVaults() {
		val locked = knownVaults.values.filter { !storage.isUnlocked(it) }.map { it.id }
		if (locked.isEmpty()) {
			return
		}
		memory.snapshot().keys.filter { key -> locked.any { key.startsWith("$it/") } }.forEach { memory.remove(it) }
		locked.forEach { knownVaults.remove(it) }
	}

	/** Removes everything stored for a vault, e.g. when it is removed from the list. */
	fun deleteVault(vaultId: Long) {
		memory.snapshot().keys.filter { it.startsWith("$vaultId/") }.forEach { memory.remove(it) }
		knownVaults.remove(vaultId)
		File(directory, vaultId.toString()).deleteRecursively()
	}

	// the memory cache is keyed without the vault's cryptor, so peek() never needs it
	private fun key(vault: Vault, file: CloudFileModel, size: ThumbnailSize): String {
		return "${vault.id}/${identifier(file, size)}"
	}

	private fun identifier(file: CloudFileModel, size: ThumbnailSize): String = size.nameInput(file.path, file.modified?.time, file.size)

	// a vault is registered for evictLockedVaults only here, while unlocked, just before its bitmap is put
	private fun remember(vault: Vault, key: String, thumbnail: Bitmap): Boolean {
		return WhileUnlocked.put({ storage.isUnlocked(vault) }, {
			knownVaults[vault.id] = vault
			memory.put(key, thumbnail)
		}, { memory.remove(key) })
	}

	/** Where a thumbnail is stored: a directory per vault, the name from the vault's cryptor. Null while the vault is locked. */
	private fun storedFile(vault: Vault, file: CloudFileModel, size: ThumbnailSize): File? {
		return storage.nameOf(vault, identifier(file, size))?.let { File(File(directory, vault.id.toString()), it) }
	}

	private fun decode(image: ByteArray, px: Int): Bitmap? {
		val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		BitmapFactory.decodeByteArray(image, 0, image.size, bounds)
		if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
			return null
		}
		var sample = 1
		while (bounds.outWidth / (sample * 2) >= px && bounds.outHeight / (sample * 2) >= px) {
			sample *= 2
		}
		val bitmap = BitmapFactory.decodeByteArray(image, 0, image.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
		return rotateToExif(bitmap, image)
	}

	private fun rotateToExif(bitmap: Bitmap, image: ByteArray): Bitmap {
		val degrees = try {
			when (ExifInterface(ByteArrayInputStream(image)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
				ExifInterface.ORIENTATION_ROTATE_90 -> 90f
				ExifInterface.ORIENTATION_ROTATE_180 -> 180f
				ExifInterface.ORIENTATION_ROTATE_270 -> 270f
				else -> 0f
			}
		} catch (e: Exception) {
			0f
		}
		if (degrees == 0f) {
			return bitmap
		}
		val matrix = Matrix().apply { postRotate(degrees) }
		return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
	}

	companion object {

		const val MAX_IMAGE_BYTES = 20L * 1024L * 1024L
	}
}
