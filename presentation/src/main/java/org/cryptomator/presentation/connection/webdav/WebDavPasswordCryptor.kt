package org.cryptomator.presentation.connection.webdav

import android.content.Context
import org.cryptomator.domain.exception.UnableToDecryptWebdavPasswordException
import org.cryptomator.util.crypto.CredentialCryptor
import javax.inject.Inject

class WebDavPasswordCryptor @Inject constructor(private val context: Context) {

	fun encrypt(password: String): String = CredentialCryptor.getInstance(context).encrypt(password)

	fun decrypt(password: String): String {
		return try {
			CredentialCryptor.getInstance(context).decrypt(password)
		} catch (e: RuntimeException) {
			throw UnableToDecryptWebdavPasswordException(e)
		}
	}
}
