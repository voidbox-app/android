package org.cryptomator.presentation.connection.webdav

import android.os.Bundle
import android.view.inputmethod.EditorInfo
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import org.cryptomator.generator.Fragment
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.FragmentSetupWebdavBinding
import org.cryptomator.presentation.model.WebDavCloudModel
import org.cryptomator.presentation.presenter.WebDavAddOrChangePresenter
import org.cryptomator.presentation.ui.fragment.BaseFragment
import org.cryptomator.util.crypto.CredentialCryptor
import org.cryptomator.util.crypto.FatalCryptoException
import javax.inject.Inject
import timber.log.Timber

@Fragment
class WebDavAddOrChangeFragment : BaseFragment<FragmentSetupWebdavBinding>(FragmentSetupWebdavBinding::inflate) {

	@Inject
	lateinit var webDavAddOrChangePresenter: WebDavAddOrChangePresenter

	private var cloudId: Long? = null
	private var certificate: String? = null
	private var urlPortWatcherAdded = false
	private var redirectAddress: String? = null

	private val webDavCloudModel: WebDavCloudModel?
		get() = arguments?.getSerializable(ARG_WEBDAV_CLOUD) as? WebDavCloudModel

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		redirectAddress = savedInstanceState?.getString(REDIRECT_ADDRESS)
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putString(REDIRECT_ADDRESS, redirectAddress)
	}

	override fun setupView() {
		binding.createCloudButton.setOnClickListener { createCloud() }
		binding.copyRedirectAddressButton.setOnClickListener { redirectAddress?.let { webDavAddOrChangePresenter.onCopyRedirectAddressClicked(it) } }
		binding.createCloudButton.setOnEditorActionListener { _, actionId, _ ->
			if (actionId == EditorInfo.IME_ACTION_DONE) {
				createCloud()
			}
			false
		}

		binding.urlPortEditText.text?.length?.let { binding.urlPortEditText.setSelection(it) }
		// before the watcher: setting the values of a saved connection is no edit of the user
		showEditableCloudContent(webDavCloudModel)
		// binding lives as long as this fragment instance, which may create its view more than once: one watcher only
		if (!urlPortWatcherAdded) {
			binding.urlPortEditText.doAfterTextChanged { clearSignInRedirected() }
			urlPortWatcherAdded = true
		}
		// the field restores its error itself after a configuration change; the button follows it
		binding.copyRedirectAddressButton.isVisible = redirectAddress != null && binding.tilUrlPort.error != null
		// the text was set without the watcher: by the saved connection above or by the restored view state
		showHttpWarningIfRequired()
	}

	private fun showHttpWarningIfRequired() {
		// a helper text set while the field shows an error would take the error's place; clearSignInRedirected() calls this again
		if (binding.tilUrlPort.error == null) {
			binding.tilUrlPort.helperText = if (WebDavAddOrChangePresenter.isHttpAddress(binding.urlPortEditText.text)) {
				getString(R.string.screen_webdav_settings_msg_http_not_encrypted)
			} else {
				null
			}
		}
	}

	private fun showEditableCloudContent(webDavCloudModel: WebDavCloudModel?) {
		if (webDavCloudModel != null) {
			binding.urlPortEditText.setText(webDavCloudModel.url())
			binding.userNameEditText.setText(webDavCloudModel.username())
			binding.passwordEditText.setText(getPassword(webDavCloudModel.accessToken()))
			cloudId = webDavCloudModel.id()
			certificate = webDavCloudModel.certificate()
		}
	}

	private fun getPassword(password: String?): String {
		return if (password != null) {
			try {
				CredentialCryptor //
					.getInstance(activity?.applicationContext) //
					.decrypt(password)
			} catch (e: FatalCryptoException) {
				Timber.tag("WebdavAddOrCangeFragmnt").e(e, "Unable to decrypt password, clearing it")
				""
			}
		} else ""
	}

	private fun createCloud() {
		val urlPort = binding.urlPortEditText.text.toString().trim()
		val username = binding.userNameEditText.text.toString().trim()
		val password = binding.passwordEditText.text.toString().trim()

		clearSignInRedirected()
		webDavAddOrChangePresenter.checkUserInput(urlPort, username, password, cloudId, certificate)
	}

	fun showSignInRedirected(address: String) {
		redirectAddress = address
		binding.tilUrlPort.error = getString(R.string.error_sign_in_redirected, address)
		binding.copyRedirectAddressButton.isVisible = true
	}

	private fun clearSignInRedirected() {
		redirectAddress = null
		binding.tilUrlPort.error = null
		binding.tilUrlPort.isErrorEnabled = false
		binding.copyRedirectAddressButton.isVisible = false
		showHttpWarningIfRequired()
	}

	fun hideKeyboard() {
		hideKeyboard(binding.passwordEditText)
	}

	companion object {

		private const val ARG_WEBDAV_CLOUD = "WEBDAV_CLOUD"
		private const val REDIRECT_ADDRESS = "redirectAddress"

		fun newInstance(cloudModel: WebDavCloudModel?): WebDavAddOrChangeFragment {
			val result = WebDavAddOrChangeFragment()
			val args = Bundle()
			args.putSerializable(ARG_WEBDAV_CLOUD, cloudModel)
			result.arguments = args
			return result
		}
	}

}
