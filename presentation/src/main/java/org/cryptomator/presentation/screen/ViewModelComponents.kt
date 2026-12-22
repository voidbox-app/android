package org.cryptomator.presentation.screen

import android.app.Activity
import org.cryptomator.presentation.CryptomatorApp
import org.cryptomator.presentation.di.component.DaggerViewModelComponent
import org.cryptomator.presentation.di.component.ViewModelComponent

fun Activity.viewModelComponent(): ViewModelComponent =
	DaggerViewModelComponent.builder().applicationComponent((application as CryptomatorApp).component).build()
