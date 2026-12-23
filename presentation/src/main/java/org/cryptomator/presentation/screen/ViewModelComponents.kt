package org.cryptomator.presentation.screen

import android.app.Activity
import org.cryptomator.presentation.CryptomatorApp
import org.cryptomator.presentation.di.component.DaggerViewModelComponent
import org.cryptomator.presentation.di.component.ViewModelComponent

/**
 * Provides the component used by an Activity to obtain its ViewModel factory in `setupView()`.
 */
fun Activity.viewModelComponent(): ViewModelComponent =
	DaggerViewModelComponent.builder().applicationComponent((application as CryptomatorApp).component).build()
