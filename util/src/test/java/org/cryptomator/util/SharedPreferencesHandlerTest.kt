package org.cryptomator.util

import android.content.Context
import android.content.SharedPreferences
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever

class SharedPreferencesHandlerTest {

	private val editor: SharedPreferences.Editor = mock()
	private val preferences: SharedPreferences = mock {
		on { edit() } doReturn editor
	}
	private val context: Context = mock {
		on { getSharedPreferences(any(), any()) } doReturn preferences
	}

	@Test
	fun testRemoveLicenseDataRemovesTheLicenseTokenAndTheMail() {
		SharedPreferencesHandler(context).removeLicenseData()

		verify(editor).remove("mail")
		verify(editor).remove("licenseToken")
		verify(editor).commit()
		verifyNoMoreInteractions(editor)
	}

	@Test
	fun `the Microsoft workaround is written synchronously`() {
		whenever(editor.putBoolean(any(), any())).thenReturn(editor)

		SharedPreferencesHandler(context).turnOnMicrosoftWorkaround()

		verify(editor).putBoolean("shareOfficeFilePublicly", true)
		verify(editor).commit()
	}
}
