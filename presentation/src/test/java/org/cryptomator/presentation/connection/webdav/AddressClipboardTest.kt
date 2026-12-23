package org.cryptomator.presentation.connection.webdav

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import org.cryptomator.presentation.R
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

class AddressClipboardTest {

	@Test
	fun `copying the address puts exactly it into the clipboard`() {
		val address = "https://www.example.com"
		val clip = mock<ClipData>()
		val clipboard = mock<ClipboardManager>()
		val context = mock<Context> { on { getSystemService(ClipboardManager::class.java) } doReturn clipboard }
		Mockito.mockStatic(ClipData::class.java).use { clipData ->
			Mockito.mockStatic(Toast::class.java).use { toast ->
				clipData.`when`<ClipData> { ClipData.newPlainText(any(), eq(address)) }.thenReturn(clip)
				toast.`when`<Toast> { Toast.makeText(any(), any<Int>(), any()) }.thenReturn(mock())

				AddressClipboard.copy(context, address)

				verify(clipboard).setPrimaryClip(clip)
				// unit tests run with SDK_INT 0, so the notice of the app is shown
				toast.verify { Toast.makeText(context, R.string.error_sign_in_redirected_address_copied, Toast.LENGTH_SHORT) }
			}
		}
	}
}
