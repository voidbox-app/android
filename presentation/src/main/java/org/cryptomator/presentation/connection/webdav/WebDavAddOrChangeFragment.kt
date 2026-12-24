package org.cryptomator.presentation.connection.webdav

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.activityViewModels
import org.cryptomator.generator.Fragment
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.FragmentSetupWebdavBinding
import org.cryptomator.presentation.screen.renderWhileStarted
import org.cryptomator.presentation.ui.fragment.BaseFragment

@Fragment
class WebDavAddOrChangeFragment : BaseFragment<FragmentSetupWebdavBinding>(FragmentSetupWebdavBinding::inflate) {

	private val viewModel: WebDavAddOrChangeViewModel by activityViewModels()

	private var storedValuesShown = false

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		binding.urlPortEditText.text?.length?.let { binding.urlPortEditText.setSelection(it) }
		storedValuesShown = savedInstanceState?.getBoolean(STORED_VALUES_SHOWN) ?: false
		(viewModel.state.value.pendingContent as? FormContent.PasswordSnapshot)?.let {
			binding.passwordEditText.onRestoreInstanceState(it.state)
			viewModel.contentTaken()
		}
		renderWhileStarted(viewModel.state, ::render)
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putBoolean(STORED_VALUES_SHOWN, storedValuesShown)
	}

	private fun render(state: WebDavAddOrChangeState) {
		val editable = !state.loading || storedValuesShown
		listOf(binding.urlPortEditText, binding.userNameEditText, binding.passwordEditText).forEach { it.isEnabled = editable }
		binding.createCloudButton.isEnabled = !state.loading
		(state.pendingContent as? FormContent.StoredConnection)?.let(::takeStoredValues)
	}

	private fun takeStoredValues(connection: FormContent.StoredConnection) {
		// after process death the platform has put back what was typed, and the stored password belongs only to the stored address
		if (!storedValuesShown) {
			binding.urlPortEditText.setText(connection.address)
			binding.userNameEditText.setText(connection.userName)
			binding.passwordEditText.setText(connection.password)
			storedValuesShown = true
		}
		viewModel.contentTaken()
	}

	override fun setupView() {
		binding.createCloudButton.setOnClickListener { createCloud() }
		binding.copyRedirectAddressButton.setOnClickListener { viewModel.state.value.redirectAddress?.let { AddressClipboard.copy(requireContext(), it) } }
		binding.createCloudButton.setOnEditorActionListener { _, actionId, _ ->
			if (actionId == EditorInfo.IME_ACTION_DONE) {
				createCloud()
			}
			false
		}
		// here and not in onViewCreated: the text Android restored until now is no edit of the user
		binding.urlPortEditText.doAfterTextChanged {
			viewModel.forgetRedirectAddress()
			showHttpWarningIfRequired()
		}
		showRedirectAddress(viewModel.state.value.redirectAddress)
	}

	fun showRedirectAddress(address: String?) {
		binding.tilUrlPort.error = address?.let { getString(R.string.error_sign_in_redirected, it) }
		binding.tilUrlPort.isErrorEnabled = address != null
		binding.copyRedirectAddressButton.isVisible = address != null
		showHttpWarningIfRequired()
	}

	private fun showHttpWarningIfRequired() {
		// a helper text set while the field shows an error would take the error's place; showRedirectAddress() calls this again
		if (binding.tilUrlPort.error == null) {
			binding.tilUrlPort.helperText = if (WebDavAddOrChangeViewModel.isHttpAddress(binding.urlPortEditText.text)) {
				getString(R.string.screen_webdav_settings_msg_http_not_encrypted)
			} else {
				null
			}
		}
	}

	private fun createCloud() {
		val urlPort = binding.urlPortEditText.text.toString().trim()
		val username = binding.userNameEditText.text.toString().trim()
		val password = binding.passwordEditText.text.toString().trim()
		viewModel.connect(urlPort, username, password)
	}

	fun keepPassword() {
		if (view != null) {
			binding.passwordEditText.onSaveInstanceState()?.let { viewModel.keepPassword(it) }
		}
	}

	fun hideKeyboard() {
		hideKeyboard(binding.passwordEditText)
	}

	private companion object {

		const val STORED_VALUES_SHOWN = "storedValuesShown"
	}
}
