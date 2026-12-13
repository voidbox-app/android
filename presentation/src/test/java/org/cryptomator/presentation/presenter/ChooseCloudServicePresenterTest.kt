package org.cryptomator.presentation.presenter

import android.app.Activity
import android.content.Context
import android.content.Intent
import org.cryptomator.domain.usecases.cloud.GetCloudsUseCase
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.model.CloudTypeModel
import org.cryptomator.presentation.model.mappers.CloudModelMapper
import org.cryptomator.presentation.ui.activity.CloudConnectionListActivity
import org.cryptomator.presentation.ui.activity.view.ChooseCloudServiceView
import org.cryptomator.presentation.workflow.AddExistingVaultWorkflow
import org.cryptomator.presentation.workflow.CreateNewVaultWorkflow
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.Serializable

class ChooseCloudServicePresenterTest {

	private val activity = mock<Activity>()
	private val context = mock<Context>()
	private val view = mock<ChooseCloudServiceView>()

	private lateinit var inTest: ChooseCloudServicePresenter

	@BeforeEach
	fun setup() {
		whenever(view.activity()).thenReturn(activity)
		whenever(view.context()).thenReturn(context)
		whenever(context.getString(R.string.screen_cloud_connections_title)).thenReturn("Choose a location")
		inTest = ChooseCloudServicePresenter(mock<GetCloudsUseCase>(), mock<CloudModelMapper>(), mock<AddExistingVaultWorkflow>(), mock<CreateNewVaultWorkflow>(), mock<ExceptionHandlers>())
		inTest.view = view
	}

	@Test
	fun testResumedOffersOnlyTheCloudsWithoutApiKeys() {
		inTest.resumed()

		verify(view).render(listOf(CloudTypeModel.NEXTCLOUD, CloudTypeModel.WEBDAV, CloudTypeModel.S3, CloudTypeModel.LOCAL))
	}

	@Test
	fun testNextcloudOpensItsConnectionList() {
		val targets = mutableListOf<Any?>()
		Mockito.mockConstruction(Intent::class.java) { _, construction -> targets.add(construction.arguments().getOrNull(1)) }.use { intents ->
			inTest.cloudPicked(CloudTypeModel.NEXTCLOUD)

			assertThat(targets, `is`(listOf<Any?>(CloudConnectionListActivity::class.java)))
			val intent = intents.constructed().single()
			verify(intent).putExtra("cloudType", CloudTypeModel.NEXTCLOUD as Serializable)
			verify(intent).putExtra("dialogTitle", "Choose a location")
			verify(intent).putExtra("finishOnCloudItemClick", true as Serializable)
			verify(activity).startActivityForResult(eq(intent), any())
		}
	}
}
