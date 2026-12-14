package org.cryptomator.data.cloud.crypto

import com.google.common.io.BaseEncoding
import org.cryptomator.cryptolib.api.Cryptor
import org.cryptomator.cryptolib.common.DecryptingReadableByteChannel
import org.cryptomator.cryptolib.common.EncryptingWritableByteChannel
import org.cryptomator.cryptolib.common.MessageDigestSupplier
import org.cryptomator.domain.Vault
import org.cryptomator.domain.exception.MissingCryptorException
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.charset.StandardCharsets
import timber.log.Timber

/**
 * Keeps thumbnails of a vault's files on the device with the vault's own cryptor: a thumbnail is written and read
 * as the content of a vault file, and its name is made as the name of a vault file. Nothing here works while the
 * vault is locked.
 */
class ThumbnailStorage(private val cryptors: Cryptors) {

	/** Whether the vault's cryptor is present and usable. */
	fun isUnlocked(vault: Vault): Boolean = cryptorOf(vault) != null

	/**
	 * The name a thumbnail is stored under: [identifier] encrypted as a file name of the vault, then shortened the
	 * way the vault shortens long names, so every name has the same length. Null while the vault is locked.
	 */
	fun nameOf(vault: Vault, identifier: String): String? {
		val cryptor = cryptorOf(vault) ?: return null
		return try {
			val encrypted = cryptor.fileNameCryptor().encryptFilename(BaseEncoding.base64Url(), identifier, STORE_LABEL.toByteArray(StandardCharsets.UTF_8))
			BaseEncoding.base64Url().encode(MessageDigestSupplier.SHA1.get().digest(encrypted.toByteArray(StandardCharsets.UTF_8)))
		} catch (e: IllegalStateException) {
			// the vault locked meanwhile
			null
		}
	}

	/**
	 * Writes [content] to a temporary file that takes the place of [target] only when complete. False when nothing
	 * was stored, as when the vault is locked or locks meanwhile.
	 */
	fun write(vault: Vault, target: File, content: ByteArray): Boolean {
		val cryptor = cryptorOf(vault) ?: return false
		var temporary: File? = null
		return try {
			temporary = File.createTempFile(TEMPORARY_PREFIX, TEMPORARY_SUFFIX, target.parentFile)
			Channels.newChannel(FileOutputStream(temporary)).use { channel ->
				EncryptingWritableByteChannel(channel, cryptor).use { encryptingChannel ->
					val buffer = ByteBuffer.wrap(content)
					while (buffer.hasRemaining()) {
						encryptingChannel.write(buffer)
					}
				}
			}
			// A file written while the vault was being locked is not put in place: only what was written with the
			// cryptor usable from start to end is kept.
			if (cryptor.isDestroyed) {
				return false
			}
			if (!temporary.renameTo(target)) {
				throw IOException("Could not move the thumbnail into place")
			}
			true
		} catch (e: Exception) {
			if (!cryptor.isDestroyed) {
				Timber.tag("Thumbnails").w(e, "Could not store thumbnail")
			}
			false
		} finally {
			temporary?.delete()
		}
	}

	/**
	 * The content of a stored thumbnail, or null when it cannot be read. A file the unlocked vault cannot read, or
	 * one larger than a thumbnail can be, is deleted; a file that could not be read because the vault is locked, or
	 * locked meanwhile, stays.
	 */
	fun read(vault: Vault, stored: File): ByteArray? {
		val cryptor = cryptorOf(vault) ?: return null
		return try {
			if (stored.length() > MAX_STORED_BYTES) {
				throw IOException("Stored file is larger than a thumbnail")
			}
			val content = ByteArrayOutputStream()
			Channels.newChannel(FileInputStream(stored)).use { channel ->
				DecryptingReadableByteChannel(channel, cryptor, true).use { decryptingChannel ->
					val buffer = ByteBuffer.allocate(cryptor.fileContentCryptor().cleartextChunkSize())
					while (decryptingChannel.read(buffer) != -1) {
						buffer.flip()
						content.write(buffer.array(), 0, buffer.remaining())
						buffer.clear()
					}
				}
			}
			content.toByteArray()
		} catch (e: Exception) {
			if (!cryptor.isDestroyed) {
				Timber.tag("Thumbnails").w(e, "Dropping unreadable thumbnail")
				stored.delete()
			}
			null
		}
	}

	private fun cryptorOf(vault: Vault): Cryptor? {
		return try {
			cryptors[vault].get().takeUnless { it.isDestroyed }
		} catch (e: MissingCryptorException) {
			null
		}
	}

	companion object {

		// passed with every name where a vault passes the ID of the file's directory: the one place all thumbnails are in
		private const val STORE_LABEL = "voidbox-thumbnails"

		/** Stored files above this size are not read: a thumbnail is a small picture, far below it. */
		internal const val MAX_STORED_BYTES = 4L * 1024L * 1024L
		private const val TEMPORARY_PREFIX = "thumbnail"
		private const val TEMPORARY_SUFFIX = ".tmp"
	}
}
