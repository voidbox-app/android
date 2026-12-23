package org.cryptomator.presentation.connection.webdav

import android.content.Context
import org.cryptomator.util.crypto.CredentialCryptor
import org.cryptomator.util.crypto.FatalCryptoException
import javax.inject.Inject
import timber.log.Timber

class WebDavPasswordCryptor @Inject constructor(private val context: Context) {

	fun encrypt(password: String): String = CredentialCryptor.getInstance(context).encrypt(password)

	fun decryptOrEmpty(password: String): String {
		return try {
			CredentialCryptor.getInstance(context).decrypt(password)
		} catch (e: FatalCryptoException) {
			Timber.tag("WebDavPasswordCryptor").e(e, "Unable to decrypt password, clearing it")
			""
		}
	}
}
