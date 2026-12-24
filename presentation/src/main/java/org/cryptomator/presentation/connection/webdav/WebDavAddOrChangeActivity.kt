package org.cryptomator.presentation.connection.webdav

import android.Manifest
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.cryptomator.generator.Activity
import org.cryptomator.generator.InjectIntent
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.ActivityLayoutBinding
import org.cryptomator.presentation.intent.WebDavAddOrChangeIntent
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.model.ProgressStateModel
import org.cryptomator.presentation.model.WebDavCloudModel
import org.cryptomator.presentation.presenter.AuthenticateCloudPresenter
import org.cryptomator.presentation.presenter.Presenter
import org.cryptomator.presentation.screen.closeAtOnceWhenWorkIsDone
import org.cryptomator.presentation.screen.renderDialog
import org.cryptomator.presentation.screen.renderWhileStarted
import org.cryptomator.presentation.screen.viewModelComponent
import org.cryptomator.presentation.ui.activity.BaseActivity
import org.cryptomator.presentation.ui.dialog.GenericProgressDialog
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import javax.inject.Inject

@Activity
class WebDavAddOrChangeActivity : BaseActivity<ActivityLayoutBinding>(ActivityLayoutBinding::inflate) {

	@Inject
	lateinit var authenticationExceptionHandler: AuthenticationExceptionHandler

	@InjectIntent
	lateinit var webDavAddOrChangeIntent: WebDavAddOrChangeIntent

	private val viewModel: WebDavAddOrChangeViewModel by viewModels {
		viewModelFactory { initializer { viewModelComponent().webDavAddOrChangeViewModelFactory().create(webDavAddOrChangeIntent.connectionId()) } }
	}

	private val localNetworkPermission = registerForActivityResult(RequestPermission()) { viewModel.onLocalNetworkPermissionAnswered(it) }
	private val signIn = registerForActivityResult(StartActivityForResult()) { viewModel.onSignInFinished(it.data?.let(::acceptedCertificate)) }

	override fun setupView() {
		binding.mtToolbar.toolbar.setTitle(R.string.screen_webdav_settings_title)
		setSupportActionBar(binding.mtToolbar.toolbar)
		closeAtOnceWhenWorkIsDone(viewModel.state, { it.stored }, ::closeAfterStoring)
		renderWhileStarted(viewModel.state, ::render)
	}

	override fun createFragment(): Fragment = WebDavAddOrChangeFragment()

	private fun render(state: WebDavAddOrChangeState) {
		if (state.connectionUnavailable) {
			finish()
			return
		}
		val fragment = webDavAddOrChangeFragment()
		fragment?.showRedirectAddress(state.redirectAddress)
		if (state.connecting) {
			fragment?.hideKeyboard()
		}
		supportFragmentManager.renderDialog(CONNECTION_PROGRESS, state.connecting) {
			GenericProgressDialog.create(ProgressModel(ProgressStateModel.AUTHENTICATION), locksOrientation = false)
		}
		state.request?.let {
			viewModel.requestLaunched()
			launch(it)
		}
		state.message?.let {
			showMessage(it)
			viewModel.messageShown()
		}
		state.error?.let {
			exceptionMappings.handle(this, it)
			viewModel.errorShown()
		}
	}

	private fun closeAfterStoring() {
		setResult(RESULT_OK)
		finish()
	}

	private fun launch(request: ConnectionRequest) = when (request) {
		is ConnectionRequest.LocalNetworkPermission -> localNetworkPermission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
		is ConnectionRequest.SignIn -> signIn.launch(authenticationExceptionHandler.signInIntentOfUnsavedConnection(this, request.error))
	}

	private fun acceptedCertificate(result: Intent): String? {
		return if (result.getBooleanExtra(AuthenticateCloudPresenter.WEBDAV_ACCEPTED_UNTRUSTED_CERTIFICATE, false)) {
			IntentCompat.getSerializableExtra(result, Presenter.SINGLE_RESULT, WebDavCloudModel::class.java)?.certificate()
		} else {
			null
		}
	}

	override fun onDestroy() {
		if (isChangingConfigurations) {
			webDavAddOrChangeFragment()?.keepPassword()
		}
		super.onDestroy()
	}

	private fun webDavAddOrChangeFragment(): WebDavAddOrChangeFragment? = getCurrentFragment(R.id.fragment_container) as? WebDavAddOrChangeFragment

	companion object {

		private const val CONNECTION_PROGRESS = "connectionProgress"
	}
}
