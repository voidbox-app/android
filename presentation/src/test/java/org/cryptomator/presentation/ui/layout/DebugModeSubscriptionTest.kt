package org.cryptomator.presentation.ui.layout

import android.content.Context
import android.content.SharedPreferences
import org.cryptomator.util.SharedPreferencesHandler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

class DebugModeSubscriptionTest {

	private var storedDebugMode = false
	private val preferences = mock<SharedPreferences> { on { getBoolean(eq("debugMode"), any()) } doAnswer { storedDebugMode } }
	private val context = mock<Context> { on { getSharedPreferences(any(), any()) } doReturn preferences }

	@Test
	fun followsTheStoredDebugModeUntilStopped() {
		val handler = SharedPreferencesHandler(context)
		val listener = argumentCaptor<SharedPreferences.OnSharedPreferenceChangeListener>()
		verify(preferences).registerOnSharedPreferenceChangeListener(listener.capture())
		val shown = mutableListOf<Boolean>()

		val subscription = DebugModeSubscription(handler) { shown.add(it) }
		subscription.start()
		assertEquals(listOf(false), shown)

		storedDebugMode = true
		listener.firstValue.onSharedPreferenceChanged(preferences, "debugMode")
		assertEquals(listOf(false, true), shown)

		storedDebugMode = false
		listener.firstValue.onSharedPreferenceChanged(preferences, "debugMode")
		assertEquals(listOf(false, true, false), shown)

		subscription.stop()
		storedDebugMode = true
		listener.firstValue.onSharedPreferenceChanged(preferences, "debugMode")
		assertEquals(listOf(false, true, false), shown)
	}
}
