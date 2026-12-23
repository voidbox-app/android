package org.cryptomator.presentation.settings

import android.content.Context
import android.os.PowerManager
import org.cryptomator.presentation.service.PhotoContentJob
import javax.inject.Inject

class AutoUploadJob @Inject constructor(private val context: Context) {

	fun schedule() = PhotoContentJob.scheduleJob(context)

	fun cancel() = PhotoContentJob.cancelJob(context)

	fun isBatteryUseOptimized(): Boolean {
		val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
		return !powerManager.isIgnoringBatteryOptimizations(context.packageName)
	}
}
