package org.cryptomator.presentation.ui.dialog

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.viewbinding.ViewBinding
import org.cryptomator.generator.Dialog
import org.cryptomator.presentation.BuildConfig
import org.cryptomator.presentation.util.KeyboardHelper
import org.cryptomator.util.SharedPreferencesHandler
import java.util.function.Supplier

abstract class BaseDialog<Callback, VB : ViewBinding>(val bindingFactory: (LayoutInflater, ViewGroup?, Boolean) -> VB) : DialogFragment() {

	private lateinit var customDialog: View

	protected lateinit var binding: VB

	var callback: Callback? = null

	protected abstract fun setupDialog(builder: AlertDialog.Builder): android.app.Dialog
	protected abstract fun setupView()

	fun show(fragmentManager: FragmentManager) {
		show(fragmentManager, javaClass.simpleName)
	}

	private var holdsOrientationLock = false
	private var orientationBeforeLock = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

	override fun onAttach(context: Context) {
		super.onAttach(context)
		callback = context as Callback
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		savedInstanceState?.let {
			holdsOrientationLock = it.getBoolean(HOLDS_ORIENTATION_LOCK)
			orientationBeforeLock = it.getInt(ORIENTATION_BEFORE_LOCK, ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
		}
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putBoolean(HOLDS_ORIENTATION_LOCK, holdsOrientationLock)
		outState.putInt(ORIENTATION_BEFORE_LOCK, orientationBeforeLock)
	}

	override fun onCreateDialog(savedInstanceState: Bundle?): android.app.Dialog {
		val inflater = LayoutInflater.from(context)
		binding = bindingFactory(inflater, null, false)

		val builder = MaterialAlertDialogBuilder(requireActivity())
		builder.setView(binding.root)
		setupDialog(builder)

		val dialog = builder.create()
		dialog.window?.decorView?.filterTouchesWhenObscured = disableDialogWhenObscured()

		return dialog
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
		return binding.root
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		applySecureScreenFlag()
		setupView()
	}

	protected fun applySecureScreenFlag() {
		val config = javaClass.getAnnotation(Dialog::class.java)
		if (config?.secure == true && SharedPreferencesHandler(requireContext()).secureScreen() && !BuildConfig.DEBUG) {
			dialog?.window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
		} else {
			dialog?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
		}
	}

	protected open fun disableDialogWhenObscured(): Boolean {
		return SharedPreferencesHandler(requireContext()).disableAppWhenObscured()
	}

	fun onWaitForResponse(view: View) {
		view.isFocusable = false
		allowClosingDialog(false)
		enableButtons(false)
		hideKeyboard(view)
		enableOrientationChange(false)
	}

	fun enableOrientationChange(enable: Boolean) {
		val activity = activity ?: return
		if (enable) {
			if (holdsOrientationLock) {
				holdsOrientationLock = false
				activity.requestedOrientation = orientationBeforeLock
			}
		} else {
			if (!holdsOrientationLock) {
				holdsOrientationLock = true
				orientationBeforeLock = activity.requestedOrientation
			}
			activity.requestedOrientation = if (isLandscape) //
				ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else  //
				ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
		}
	}

	override fun onDestroy() {
		val activity = activity
		if (holdsOrientationLock && activity != null && !activity.isChangingConfigurations) {
			// Posted, so that a dialog shown in place of this one has locked by then and takes the lock over without a rotation in between
			val restore = orientationBeforeLock
			val fragmentManager = activity.supportFragmentManager
			Handler(Looper.getMainLooper()).post {
				if (activity.isFinishing || activity.isDestroyed) {
					return@post
				}
				val successor = fragmentManager.fragments.firstOrNull { it !== this && it is BaseDialog<*, *> && it.holdsOrientationLock } as BaseDialog<*, *>?
				if (successor != null) {
					successor.orientationBeforeLock = restore
				} else {
					activity.requestedOrientation = restore
				}
			}
		}
		holdsOrientationLock = false
		super.onDestroy()
	}

	private val isLandscape: Boolean
		get() = requireContext().resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

	fun onErrorResponse(view: View?) {
		view?.let { it.isFocusableInTouchMode = true }
		allowClosingDialog(true)
		enableButtons(true)
	}

	private fun enableButtons(enabled: Boolean) {
		val dialog = dialog as? AlertDialog
		dialog?.getButton(android.app.Dialog.BUTTON_POSITIVE)?.isEnabled = enabled
		dialog?.getButton(android.app.Dialog.BUTTON_NEGATIVE)?.isEnabled = enabled
	}

	fun allowClosingDialog(allow: Boolean) {
		// prevent closing the dialog on back key press
		dialog?.setCancelable(allow)
		// prevent closing the dialog on touch events outside the dialog
		dialog?.setCanceledOnTouchOutside(allow)
	}

	fun showKeyboard(dialog: android.app.Dialog) {
		KeyboardHelper.showKeyboardForDialog(dialog)
	}

	protected fun hideKeyboard(view: View) {
		KeyboardHelper.hideKeyboard(requireActivity(), view)
	}

	protected fun registerOnEditorDoneActionAndPerformButtonClick(editText: EditText, positiveButton: Supplier<Button>) {
		editText.setOnEditorActionListener { _: TextView?, actionId: Int, _: KeyEvent? ->
			if (actionId == EditorInfo.IME_ACTION_DONE && positiveButton.get().isEnabled) {
				positiveButton.get().performClick()
			}
			false
		}
	}

	companion object {

		private const val HOLDS_ORIENTATION_LOCK = "holdsOrientationLock"
		private const val ORIENTATION_BEFORE_LOCK = "orientationBeforeLock"
	}
}
