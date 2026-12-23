package org.cryptomator.presentation.connection.webdav

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import org.cryptomator.presentation.R

object AddressClipboard {

	/** Copies [address] as plain text; where the system does not confirm a copy itself, a short notice does. */
	fun copy(context: Context, address: String) {
		context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, address))
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
			Toast.makeText(context, R.string.error_sign_in_redirected_address_copied, Toast.LENGTH_SHORT).show()
		}
	}

	private const val CLIP_LABEL = "Server address"
}
