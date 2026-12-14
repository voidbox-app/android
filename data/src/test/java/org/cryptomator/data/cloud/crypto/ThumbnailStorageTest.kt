package org.cryptomator.data.cloud.crypto

import com.google.common.io.BaseEncoding
import org.cryptomator.cryptolib.api.Cryptor
import org.cryptomator.cryptolib.api.CryptorProvider
import org.cryptomator.cryptolib.api.FileContentCryptor
import org.cryptomator.cryptolib.api.FileHeader
import org.cryptomator.cryptolib.api.FileHeaderCryptor
import org.cryptomator.cryptolib.api.Masterkey
import org.cryptomator.cryptolib.common.MessageDigestSupplier
import org.cryptomator.domain.CloudType
import org.cryptomator.domain.Vault
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Random

class ThumbnailStorageTest {

	@TempDir
	lateinit var directory: File

	private val cryptors = Cryptors.Default()
	private val storage = ThumbnailStorage(cryptors)
	private val vault = vault(1)
	private val otherVault = vault(2)

	// two and a half chunks of the vault's file format
	private val thumbnail = ByteArray(80_000).also { Random(1).nextBytes(it) }

	private fun vault(id: Long): Vault = Vault.aVault().withId(id).withName("vault$id").withPath("/vault$id").withCloudType(CloudType.WEBDAV).withPosition(id.toInt()).build()

	private fun cryptor(scheme: CryptorProvider.Scheme, key: Int): Cryptor {
		return CryptorProvider.forScheme(scheme).provide(Masterkey(ByteArray(64) { key.toByte() }), SecureRandom())
	}

	private fun unlock(scheme: CryptorProvider.Scheme = CryptorProvider.Scheme.SIV_GCM) {
		cryptors.putIfAbsent(vault, cryptor(scheme, 1))
		cryptors.putIfAbsent(otherVault, cryptor(scheme, 2))
	}

	private fun stored(): File = File(directory, "stored").also { assertTrue(storage.write(vault, it, thumbnail)) }

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun aStoredThumbnailReadsBackUnchanged(scheme: CryptorProvider.Scheme) {
		unlock(scheme)
		val stored = stored()

		assertArrayEquals(thumbnail, storage.read(vault, stored))
		assertEquals(listOf("stored"), directory.list()!!.toList())
	}

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun aStoredThumbnailIsNotReadByAnotherVault(scheme: CryptorProvider.Scheme) {
		unlock(scheme)
		val stored = stored()

		assertNull(storage.read(otherVault, stored))
	}

	@Test
	fun aStoredThumbnailIsNotReadAfterTheLockAndStays() {
		unlock()
		val stored = stored()
		cryptors.destroyAll()

		assertFalse(storage.isUnlocked(vault))
		assertNull(storage.read(vault, stored))
		assertNull(storage.nameOf(vault, "/a/b.jpg|1|2"))
		assertTrue(stored.exists())
	}

	@Test
	fun aDestroyedCryptorThatIsStillRegisteredCountsAsLocked() {
		unlock()
		val stored = stored()
		cryptors[vault].get().destroy()

		assertFalse(storage.isUnlocked(vault))
		assertNull(storage.nameOf(vault, "/a/b.jpg|1|2"))
		assertNull(storage.read(vault, stored))
		assertTrue(stored.exists())
	}

	@Test
	fun aLockDuringTheReadKeepsTheFile() {
		unlock()
		val stored = stored()
		val cryptor = cryptors.remove(vault).get()
		cryptors.putIfAbsent(vault, object : Cryptor by cryptor {
			override fun fileHeaderCryptor(): FileHeaderCryptor {
				cryptor.destroy()
				return cryptor.fileHeaderCryptor()
			}

			override fun isDestroyed(): Boolean = cryptor.isDestroyed
		})

		assertNull(storage.read(vault, stored))
		assertTrue(stored.exists())
	}

	@Test
	fun aLockDuringTheWriteStoresNothing() {
		unlock()
		val cryptor = cryptors.remove(vault).get()
		val content = cryptor.fileContentCryptor()
		cryptors.putIfAbsent(vault, object : Cryptor by cryptor {
			// locks right after the content, a single chunk, is encrypted
			override fun fileContentCryptor(): FileContentCryptor = object : FileContentCryptor by content {
				override fun encryptChunk(cleartextChunk: ByteBuffer, chunkNumber: Long, header: FileHeader): ByteBuffer {
					return content.encryptChunk(cleartextChunk, chunkNumber, header).also { cryptor.destroy() }
				}
			}

			override fun isDestroyed(): Boolean = cryptor.isDestroyed
		})

		assertFalse(storage.write(vault, File(directory, "stored"), thumbnail.copyOf(1000)))
		assertEquals(emptyList<String>(), directory.list()!!.toList())
	}

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun aChangedFileIsRejectedAndDeleted(scheme: CryptorProvider.Scheme) {
		unlock(scheme)
		val original = stored().readBytes()
		for (position in listOf(0, original.size / 2, original.size - 1)) {
			val changed = File(directory, "changed").also { it.writeBytes(original.copyOf().also { bytes -> bytes[position] = (bytes[position] + 1).toByte() }) }
			assertNull(storage.read(vault, changed), "byte $position")
			assertFalse(changed.exists(), "byte $position")
		}
		val cut = File(directory, "cut").also { it.writeBytes(original.copyOf(original.size - 1)) }
		assertNull(storage.read(vault, cut))
		assertFalse(cut.exists())
	}

	@Test
	fun aFileLargerThanAThumbnailCanBeIsNotReadAndDeleted() {
		unlock()
		val large = File(directory, "large").also { assertTrue(storage.write(vault, it, ByteArray(ThumbnailStorage.MAX_STORED_BYTES.toInt() + 1))) }

		assertNull(storage.read(vault, large))
		assertFalse(large.exists())
	}

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun namesAreStableDistinctAndOfOneLength(scheme: CryptorProvider.Scheme) {
		unlock(scheme)
		val short = storage.nameOf(vault, "/a.jpg|1700000000000|1234")!!
		val long = storage.nameOf(vault, "/" + "folder/".repeat(100) + "a.jpg|1700000000000|1234|384")!!

		assertEquals(short, storage.nameOf(vault, "/a.jpg|1700000000000|1234"))
		assertNotEquals(short, storage.nameOf(vault, "/a.jpg|1700000000000|1235"))
		assertNotEquals(short, storage.nameOf(otherVault, "/a.jpg|1700000000000|1234"))
		assertNotEquals(short, long)
		assertEquals(short.length, long.length)
	}

	@ParameterizedTest
	@EnumSource(CryptorProvider.Scheme::class)
	fun namesDifferFromWhatTheVaultMakesWithoutTheLabel(scheme: CryptorProvider.Scheme) {
		unlock(scheme)
		val identifier = "/a.jpg|1700000000000|1234"
		val names = cryptors[vault].get().fileNameCryptor()
		val unlabelled = names.encryptFilename(BaseEncoding.base64Url(), identifier)
		val shortened = BaseEncoding.base64Url().encode(MessageDigestSupplier.SHA1.get().digest(unlabelled.toByteArray(StandardCharsets.UTF_8)))
		val directoryHash = BaseEncoding.base64Url().encode(BaseEncoding.base32().decode(names.hashDirectoryId(identifier)))

		val name = storage.nameOf(vault, identifier)

		assertNotEquals(shortened, name)
		assertNotEquals(directoryHash, name)
	}
}
