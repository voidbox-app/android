package org.cryptomator.presentation.presenter

import android.os.Bundle
import org.mockito.Mockito
import org.mockito.kotlin.mock

/** A Bundle that keeps what is put into it, for presenter state saved and restored in unit tests. */
internal fun savedState(): Bundle {
	val values = HashMap<String, Any?>()
	return mock(defaultAnswer = { invocation ->
		val name = invocation.method.name
		when {
			name.startsWith("put") && invocation.arguments.size == 2 -> {
				values[invocation.getArgument(0)] = invocation.getArgument(1)
				null
			}
			name.startsWith("get") && invocation.arguments.size == 1 && values.containsKey(invocation.getArgument<String>(0)) -> values[invocation.getArgument(0)]
			else -> Mockito.RETURNS_DEFAULTS.answer(invocation)
		}
	})
}
