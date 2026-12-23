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
import org.cryptomator.presentation.ui.fragment.BaseFragment

@Fragment
class WebDavAddOrChangeFragment : BaseFragment<FragmentSetupWebdavBinding>(FragmentSetupWebdavBinding::inflate) {

	private val viewModel: WebDavAddOrChangeViewModel by activityViewModels()

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		binding.urlPortEditText.text?.length?.let { binding.urlPortEditText.setSelection(it) }
		viewModel.state.value.pendingContent?.let { takeContent(it, restored = savedInstanceState != null) }
	}

	private fun takeContent(content: FormContent, restored: Boolean) {
		when (content) {
			is FormContent.StoredConnection -> {
				binding.urlPortEditText.setText(content.address)
				binding.userNameEditText.setText(content.userName)
				// the platform puts a typed address over the stored one next, and the stored password belongs only to the stored one
				if (!restored) {
					binding.passwordEditText.setText(content.password)
				}
			}
			is FormContent.PasswordSnapshot -> binding.passwordEditText.onRestoreInstanceState(content.state)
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
		// here and not in onViewCreated: the values set or restored until now are no edits of the user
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
}
