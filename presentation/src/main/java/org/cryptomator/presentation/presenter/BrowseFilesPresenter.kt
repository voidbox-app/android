package org.cryptomator.presentation.presenter

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.core.net.toFile
import org.cryptomator.data.cloud.crypto.CryptoFolder
import org.cryptomator.domain.Cloud
import org.cryptomator.domain.CloudFile
import org.cryptomator.domain.CloudFolder
import org.cryptomator.domain.CloudNode
import org.cryptomator.domain.Vault
import org.cryptomator.domain.di.PerView
import org.cryptomator.domain.exception.CloudNodeAlreadyExistsException
import org.cryptomator.domain.exception.EmptyDirFileException
import org.cryptomator.domain.exception.FatalBackendException
import org.cryptomator.domain.exception.NoDirFileException
import org.cryptomator.domain.exception.SymLinkException
import org.cryptomator.domain.usecases.CalculateFileHashUseCase
import org.cryptomator.domain.usecases.CloudFolderRecursiveListing
import org.cryptomator.domain.usecases.CloudNodeRecursiveListing
import org.cryptomator.domain.usecases.CopyDataUseCase
import org.cryptomator.domain.usecases.DownloadFile
import org.cryptomator.domain.usecases.GetDecryptedCloudForVaultUseCase
import org.cryptomator.domain.usecases.PrepareDownloadFilesUseCase
import org.cryptomator.domain.usecases.ResultRenamed
import org.cryptomator.domain.usecases.cloud.CreateFolderUseCase
import org.cryptomator.domain.usecases.cloud.DeleteNodesUseCase
import org.cryptomator.domain.usecases.cloud.DownloadFilesUseCase
import org.cryptomator.domain.usecases.cloud.DownloadState
import org.cryptomator.domain.usecases.cloud.GetCloudListRecursiveUseCase
import org.cryptomator.domain.usecases.cloud.GetCloudListUseCase
import org.cryptomator.domain.usecases.cloud.MoveFilesUseCase
import org.cryptomator.domain.usecases.cloud.MoveFoldersUseCase
import org.cryptomator.domain.usecases.cloud.Progress
import org.cryptomator.domain.usecases.cloud.RenameFileUseCase
import org.cryptomator.domain.usecases.cloud.RenameFolderUseCase
import org.cryptomator.domain.usecases.cloud.UploadFailure
import org.cryptomator.domain.usecases.cloud.UploadFile
import org.cryptomator.domain.usecases.cloud.UploadFilesUseCase
import org.cryptomator.domain.usecases.cloud.UploadResult
import org.cryptomator.domain.usecases.cloud.UploadState
import org.cryptomator.domain.usecases.vault.AssertUnlockedUseCase
import org.cryptomator.generator.Callback
import org.cryptomator.generator.InjectIntent
import org.cryptomator.generator.InstanceState
import org.cryptomator.presentation.CryptomatorApp
import org.cryptomator.presentation.R
import org.cryptomator.presentation.exception.ExceptionHandlers
import org.cryptomator.presentation.intent.BrowseFilesIntent
import org.cryptomator.presentation.intent.ChooseCloudNodeSettings
import org.cryptomator.presentation.intent.IntentBuilder
import org.cryptomator.presentation.intent.Intents
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.CloudFolderModel
import org.cryptomator.presentation.model.CloudModel
import org.cryptomator.presentation.model.CloudNodeModel
import org.cryptomator.presentation.model.ImagePreviewFilesStore
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.model.ProgressStateModel
import org.cryptomator.presentation.model.mappers.CloudFileModelMapper
import org.cryptomator.presentation.model.mappers.CloudFolderModelMapper
import org.cryptomator.presentation.model.mappers.CloudNodeModelMapper
import org.cryptomator.presentation.model.mappers.ProgressModelMapper
import org.cryptomator.presentation.model.mappers.ProgressStateModelMapper
import org.cryptomator.presentation.model.mappers.UploadResultModelMapper
import org.cryptomator.presentation.service.OpenWritableFileNotification
import org.cryptomator.presentation.ui.activity.view.BrowseFilesView
import org.cryptomator.presentation.ui.dialog.ExportCloudFilesDialog
import org.cryptomator.presentation.ui.dialog.FileNameDialog
import org.cryptomator.presentation.util.ContentResolverUtil
import org.cryptomator.presentation.util.DownloadFileUtil
import org.cryptomator.presentation.util.FileNameBlacklist
import org.cryptomator.presentation.util.FileUtil
import org.cryptomator.presentation.util.FolderNameBlacklist
import org.cryptomator.presentation.util.ShareFileHelper
import org.cryptomator.presentation.workflow.ActivityResult
import org.cryptomator.presentation.workflow.AddExistingVaultWorkflow
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler
import org.cryptomator.presentation.workflow.CreateNewVaultWorkflow
import org.cryptomator.presentation.workflow.Workflow
import org.cryptomator.util.ExceptionUtil
import org.cryptomator.util.SharedPreferencesHandler
import org.cryptomator.util.file.FileCacheUtils
import org.cryptomator.util.file.MimeType
import org.cryptomator.util.file.MimeTypes
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.Serializable
import java.util.function.Supplier
import javax.inject.Inject
import kotlin.reflect.KClass
import timber.log.Timber
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.reactivex.Scheduler
import io.reactivex.Single
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.CompositeDisposable
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import java.io.ByteArrayOutputStream
import java.util.Optional
import org.cryptomator.domain.CloudType
import org.cryptomator.presentation.util.FileIcon
import org.cryptomator.presentation.util.FolderListingCache
import org.cryptomator.presentation.util.ImagePreviewLists
import org.cryptomator.presentation.util.ThumbnailCache
import org.cryptomator.presentation.util.ThumbnailSize
import org.cryptomator.presentation.util.RandomAccessMediaDataSource
import org.cryptomator.presentation.util.VaultMedia
import org.cryptomator.presentation.util.OfflineFiles
import io.reactivex.Completable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@PerView
class BrowseFilesPresenter @Inject constructor( //
	private val getCloudListUseCase: GetCloudListUseCase,  //
	private val createFolderUseCase: CreateFolderUseCase,  //
	private val downloadFilesUseCase: DownloadFilesUseCase,  //
	private val deleteNodesUseCase: DeleteNodesUseCase,  //
	private val uploadFilesUseCase: UploadFilesUseCase,  //
	private val renameFileUseCase: RenameFileUseCase,  //
	private val renameFolderUseCase: RenameFolderUseCase,  //
	private val copyDataUseCase: CopyDataUseCase,  //
	private val assertUnlockedUseCase: AssertUnlockedUseCase,  //
	private val fileUtil: FileUtil,  //
	private val fileNameBlacklist: FileNameBlacklist,  //
	private val folderNameBlacklist: FolderNameBlacklist,  //
	private val moveFilesUseCase: MoveFilesUseCase,  //
	private val moveFoldersUseCase: MoveFoldersUseCase,  //
	private val getCloudListRecursiveUseCase: GetCloudListRecursiveUseCase,  //
	private val getDecryptedCloudForVaultUseCase: GetDecryptedCloudForVaultUseCase, //
	private val calculateFileHashUseCase: CalculateFileHashUseCase, //
	private val prepareDownloadFilesUseCase: PrepareDownloadFilesUseCase, //
	private val contentResolverUtil: ContentResolverUtil,  //
	private val addExistingVaultWorkflow: AddExistingVaultWorkflow,  //
	private val createNewVaultWorkflow: CreateNewVaultWorkflow,  //
	private val fileCacheUtils: FileCacheUtils,  //
	authenticationExceptionHandler: AuthenticationExceptionHandler,  //
	private val cloudNodeModelMapper: CloudNodeModelMapper,  //
	private val cloudFileModelMapper: CloudFileModelMapper,  //
	private val cloudFolderModelMapper: CloudFolderModelMapper,  //
	private val mimeTypes: MimeTypes,  //
	private val progressStateModelMapper: ProgressStateModelMapper,  //
	private val progressModelMapper: ProgressModelMapper,  //
	private val uploadResultModelMapper: UploadResultModelMapper,  //
	private val shareFileHelper: ShareFileHelper,  //
	private val downloadFileUtil: DownloadFileUtil,  //
	private val sharedPreferencesHandler: SharedPreferencesHandler,  //
	private val thumbnailCache: ThumbnailCache, //
	private val vaultMedia: VaultMedia, //
	private val offlineFiles: OfflineFiles, //
	private val folderListingCache: FolderListingCache, //
	private val imagePreviewLists: ImagePreviewLists, //
	exceptionMappings: ExceptionHandlers
) : Presenter<BrowseFilesView>(exceptionMappings) {

	private val pendingThumbnails = ArrayDeque<ThumbnailRequest>()
	private var thumbnailInFlight = false

	private val authenticationExceptionHandler: AuthenticationExceptionHandler
	private lateinit var filesForUpload: MutableMap<String, UploadFile>
	private lateinit var existingFilesForUpload: MutableMap<String, UploadFile>
	private lateinit var downloadFiles: MutableList<DownloadFile>

	private var resumedAfterAuthentication = false

	private var delayedLoading: Disposable? = null

	@InjectIntent
	lateinit var intent: BrowseFilesIntent

	@JvmField
	@InstanceState
	var uploadLocation: CloudFolderModel? = null

	@JvmField
	@InstanceState
	var uriToOpenedFile: Uri? = null

	@JvmField
	@InstanceState
	var openedCloudFile: CloudFileModel? = null

	@JvmField
	@InstanceState
	var openedCloudFileMd5: ByteArray? = null

	@JvmField
	var openWritableFileNotification: OpenWritableFileNotification? = null

	override fun workflows(): Iterable<Workflow<*>> {
		return listOf(addExistingVaultWorkflow, createNewVaultWorkflow)
	}

	override fun resumed() {
		val vault = view?.folder?.vault()
		if (vault != null) {
			assertUnlockedUseCase //
				.withVault(vault.toVault()) //
				.run(DefaultResultHandler())
		}
		setRefreshOnBackPressEnabled(enableRefreshOnBackpressSupplier.setInAction(false))
		if (!thumbnailInFlight) {
			loadNextThumbnail()
		}
	}

	fun onWindowFocusChanged(hasFocus: Boolean) {
		if (hasFocus) {
			resumed()
		}
	}

	fun onBackPressed() {
		unsubscribeAll()
		// Back may only leave selection mode and stay in this folder, whose listing is cancelled here
		hideLoading()
	}

	fun onFolderDisplayed(folder: CloudFolderModel) {
		// what the folder looked like last time appears at once; the fresh listing replaces it
		folderListingCache.get(folder)?.let { view?.showCloudNodes(it) }
		showLoadingIfSlow()
		getCloudList(folder)
		view?.updateTitle(folder)
	}

	fun onRefreshTriggered(cloudModel: CloudFolderModel) {
		cancelDelayedLoading()
		view?.showLoading(true)
		getCloudList(cloudModel)
	}

	// outlasts the slide-in of the folder: a quick listing shows no spinner, a slow one shows it once the folder is in place
	private fun showLoadingIfSlow() {
		delayedLoading?.dispose()
		delayedLoading = Completable.timer(LOADING_INDICATOR_DELAY_MILLIS, TimeUnit.MILLISECONDS, AndroidSchedulers.mainThread()) //
			.subscribe { view?.showLoading(true) }
	}

	private fun hideLoading() {
		cancelDelayedLoading()
		view?.showLoading(false)
	}

	private fun cancelDelayedLoading() {
		delayedLoading?.dispose()
		delayedLoading = null
	}

	private fun getCloudList(cloudFolderModel: CloudFolderModel) {
		storedThumbnailLookups.clear()
		pendingThumbnails.clear()
		getCloudListUseCase //
			.withFolder(cloudFolderModel.toCloudNode()) //
			.run(object : DefaultResultHandler<List<CloudNode>>() {
				override fun onSuccess(cloudNodes: List<CloudNode>) {
					if (cloudNodes.isEmpty()) {
						clearCloudList(cloudFolderModel)
					} else {
						showCloudNodesCollectionInView(cloudFolderModel, cloudNodes)
					}
					hideLoading()
				}

				override fun onError(e: Throwable) {
					hideLoading()
					when {
						authenticationExceptionHandler.handleAuthenticationException(this@BrowseFilesPresenter, e, ActivityResultCallbacks.getCloudListAfterAuthentication(cloudFolderModel)) -> {
							resumedAfterAuthentication = true
							return
						}
						e is EmptyDirFileException -> {
							view?.showNoDirFileOrEmptyDialog(e.dirName, e.filePath)
						}
						e is SymLinkException -> {
							view?.showSymLinkDialog()
						}
						e is NoDirFileException -> {
							view?.showNoDirFileOrEmptyDialog(e.cryptoFolderName, e.cloudFolderPath)
						}
						else -> {
							super.onError(e)
						}
					}
				}
			})
	}

	@Callback(dispatchResultOkOnly = false)
	fun getCloudListAfterAuthentication(result: ActivityResult, cloudFolderModel: CloudFolderModel) {
		if (result.isResultOk) {
			val cloudModel = result.getSingleResult(CloudModel::class.java)
			val cloudNode = cloudFolderModel.toCloudNode()
			if (cloudNode is CryptoFolder) {
				updatedDecryptedCloudFor(Vault.aCopyOf(cloudFolderModel.vault()!!.toVault()).withCloud(cloudModel.toCloud()).build(), cloudFolderModel)
			} else {
				updatePlaintextCloud(cloudFolderModel, cloudModel)
			}
		} else {
			Timber.tag("BrowseFilesPresenter").e("Authentication failed")
		}
	}

	private fun updatePlaintextCloud(cloudFolderModel: CloudFolderModel, updatedCloud: CloudModel) {
		cloudFolderModel.toCloudNode().withCloud(updatedCloud.toCloud())?.let {
			val folder = cloudFolderModelMapper.toModel(it)
			view?.updateActiveFolderDueToAuthenticationProblem(folder)
			getCloudList(folder)
			resumedAfterAuthentication = false
		} ?: throw FatalBackendException("cloudFolderModel with updated Cloud shouldn't be null")
	}

	private fun updatedDecryptedCloudFor(vault: Vault, cloudFolderModel: CloudFolderModel) {
		getDecryptedCloudForVaultUseCase //
			.withVault(vault) //
			.run(object : DefaultResultHandler<Cloud>() {
				override fun onSuccess(cloud: Cloud) {
					val folder = cloudFolderModelMapper.toModel(cloudFolderModel.toCloudNode().withCloud(cloud)!!)
					view?.updateActiveFolderDueToAuthenticationProblem(folder)
					getCloudList(folder)
				}

				override fun onFinished() {
					resumedAfterAuthentication = false
				}
			})
	}

	fun onCreateFolderPressed(cloudFolder: CloudFolderModel, folderName: String?) {
		createFolderUseCase //
			.withParent(cloudFolder.toCloudNode()) //
			.andFolderName(folderName) //
			.run(object : DefaultResultHandler<CloudFolder>() {
				override fun onSuccess(cloudFolder: CloudFolder) {
					addOrUpdateCloudNodeInView(cloudFolderModelMapper.toModel(cloudFolder))
					view?.closeDialog()
				}
			})
	}

	private fun copyFile(downloadFiles: List<DownloadFile>) {
		downloadFiles.forEach { downloadFile ->
			try {
				val source = FileInputStream(fileUtil.fileFor(cloudFileModelMapper.toModel(downloadFile.downloadFile)))
				copyDataUseCase //
					.withSource(source) //
					.andTarget(downloadFile.dataSink) //
					.run(object : DefaultResultHandler<Void>() {
						override fun onSuccess(t: Void?) {
							view?.showMessage(R.string.screen_file_browser_msg_file_exported)
						}

						override fun onFinished() {
							source.close()
						}
					})
			} catch (e: FileNotFoundException) {
				showError(e)
			}
		}
	}

	private fun showCloudNodesCollectionInView(folder: CloudFolderModel, cloudNodes: List<CloudNode>) {
		val cloudNodeModels = cloudNodeModelMapper.toModels(cloudNodes).filter { cloudNode -> !isBlacklistedCloudNode(cloudNode) }
		folderListingCache.put(folder, cloudNodeModels)
		view?.showCloudNodes(cloudNodeModels)
	}

	// Changes made from the app go to the adapter directly; the cached listing is dropped so the
	// next visit loads the folder instead of showing the old one.
	private fun addOrUpdateCloudNodeInView(node: CloudNodeModel<*>) {
		folderListingCache.invalidate(view?.folder)
		view?.addOrUpdateCloudNode(node)
	}

	private fun deleteCloudNodesInView(nodes: List<CloudNodeModel<*>>) {
		folderListingCache.invalidate(view?.folder)
		view?.deleteCloudNodesFromAdapter(nodes)
	}

	private fun replaceRenamedCloudNodeInView(node: CloudNodeModel<out CloudNode>) {
		folderListingCache.invalidate(view?.folder)
		view?.replaceRenamedCloudNode(node)
	}

	private fun isBlacklistedCloudNode(cloudNode: CloudNodeModel<*>): Boolean {
		return if (cloudNode is CloudFileModel) {
			fileNameBlacklist.isBlacklisted(cloudNode)
		} else {
			folderNameBlacklist.isBlacklisted(cloudNode as CloudFolderModel)
		}
	}

	private fun readFiles(cloudFiles: List<CloudFileModel>) {
		// TODO disable rotation
		downloadFilesUseCase //
			.withDownloadFiles(downloadFileUtil.createDownloadFilesFor(this, cloudFiles)) //
			.run(object : DefaultProgressAwareResultHandler<List<CloudFile>, DownloadState>() {
				override fun onFinished() {
					view?.closeDialog()
				}

				override fun onSuccess(files: List<CloudFile>) {
					handleSuccessAfterReadingFiles(files, Intent.ACTION_SEND_MULTIPLE)
				}

				override fun onError(e: Throwable) {
					view?.closeDialog()
					super.onError(e)
				}
			})
	}

	private fun readFilesWithProgress(cloudFiles: List<CloudFileModel>, actionAfterDownload: String) {
		view?.showProgress(
			cloudFiles,  //
			ProgressModel(
				progressStateModelMapper.toModel( //
					DownloadState.download(cloudFiles[0].toCloudNode())
				), 0
			)
		)
		downloadFilesUseCase //
			.withDownloadFiles(downloadFileUtil.createDownloadFilesFor(this, cloudFiles)) //
			.run(object : DefaultProgressAwareResultHandler<List<CloudFile>, DownloadState>() {
				override fun onFinished() {
					view?.hideProgress(cloudFiles)
				}

				override fun onProgress(progress: Progress<DownloadState>) {
					if (!progress.isOverallComplete) {
						view?.showProgress(
							cloudFileModelMapper.toModel(progress.state().file()),  //
							progressModelMapper.toModel(progress)
						)
					}
				}

				override fun onSuccess(files: List<CloudFile>) {
					handleSuccessAfterReadingFiles(files, actionAfterDownload)
				}

				override fun onError(e: Throwable) {
					view?.hideProgress(cloudFiles)
					super.onError(e)
				}
			})
	}

	private fun handleSuccessAfterReadingFiles(files: List<CloudFile>, actionAfterDownload: String) {
		try {
			if (Intent.ACTION_VIEW == actionAfterDownload) {
				viewFile(cloudFileModelMapper.toModel(files[0]))
			} else {
				if (Intent.ACTION_SEND_MULTIPLE == actionAfterDownload) {
					shareFiles(cloudFileModelMapper.toModels(files))
				} else {
					shareFileHelper.shareFile(this@BrowseFilesPresenter, cloudFileModelMapper.toModel(files[0]))
				}
			}
		} catch (e: ActivityNotFoundException) {
			view?.showFileTypeNotSupportedDialog(cloudFileModelMapper.toModel(files[0]))
		}
	}

	private fun exportFile(downloadFiles: List<DownloadFile>) {
		view?.showDialog(ExportCloudFilesDialog.newInstance(downloadFiles.size))
		downloadFilesUseCase //
			.withDownloadFiles(downloadFiles) //
			.run(object : DefaultProgressAwareResultHandler<List<CloudFile>, DownloadState>() {
				override fun onProgress(progress: Progress<DownloadState>) {
					view?.showProgress(progressModelMapper.toModel(progress))
				}

				override fun onSuccess(cloudFiles: List<CloudFile>) {
					view?.closeDialog()
					if (cloudFiles.size > 1) {
						view?.showMessage(R.string.screen_file_browser_msg_files_exported)
					} else {
						view?.showMessage(R.string.screen_file_browser_msg_file_exported)
					}
				}

				override fun onError(e: Throwable) {
					view?.closeDialog()
					super.onError(e)
				}
			})
	}

	private fun uploadFiles(files: List<UploadFile>) {
		uploadLocation?.let {
			uploadFilesUseCase //
				.withParent(it.toCloudNode())
				.andFiles(files) //
				.run(object : DefaultProgressAwareResultHandler<UploadResult, UploadState>() {
					override fun onProgress(progress: Progress<UploadState>) {
						if (progress.isOverallComplete) {
							// comes right before the result, which decides whether the dialog closes or shows the failed files
							return
						}
						view?.showProgress(progressModelMapper.toModel(progress))
						if (progress.isCompleteAndHasState && progress.state().isUpload) {
							onUploadFileCompleted(progress.state().file().name)
						}
					}

					override fun onSuccess(result: UploadResult) {
						result.uploaded.forEach { file -> addOrUpdateCloudNodeInView(cloudFileModelMapper.toModel(file)) }
						if (result.failed.isEmpty()) {
							onFileUploadCompleted()
						} else {
							onSomeFilesNotUploaded(result)
						}
					}

					override fun onError(e: Throwable) {
						onFileUploadError()
						if (ExceptionUtil.contains(e, CloudNodeAlreadyExistsException::class.java)) {
							ExceptionUtil.extract(e, CloudNodeAlreadyExistsException::class.java).get().message
								?.let { message -> onCloudNodeAlreadyExists(message) }
						} else {
							super.onError(e)
						}
					}
				})
		}
	}

	private fun onUploadFileCompleted(name: String) {
		filesForUpload.remove(name)
	}

	/**
	 * The files that already exist in the cloud go to the replace dialog, and only they are left to upload. The other
	 * failed files are shown as the result first; the replace dialog follows once the user has closed it.
	 */
	private fun onSomeFilesNotUploaded(result: UploadResult) {
		val (alreadyExisting, others) = result.failed.partition { it.failure.kind == UploadFailure.Kind.ALREADY_EXISTS }
		// only the files the replace dialog asks about are left to upload
		val namesOfExisting = alreadyExisting.map { it.fileName }.filter { filesForUpload.containsKey(it) }
		filesForUpload.keys.retainAll(namesOfExisting.toSet())
		// what was asked about before this upload has been answered
		existingFilesForUpload.clear()
		namesOfExisting.forEach { addToExistingFiles(it) }
		if (others.isEmpty()) {
			onFileUploadError()
			askToReplaceExistingFiles()
		} else {
			view?.showUploadResult(uploadResultModelMapper.toModel(result.uploaded.size, result.uploaded.size + result.failed.size, others))
		}
	}

	fun onUploadResultClosed() {
		askToReplaceExistingFiles()
	}

	private fun askToReplaceExistingFiles() {
		if (::existingFilesForUpload.isInitialized && existingFilesForUpload.isNotEmpty() && uploadLocation != null) {
			view?.showReplaceDialog(ArrayList(existingFilesForUpload.keys), filesForUpload.size)
		} else {
			uploadLocation = null
		}
	}

	private fun onCloudNodeAlreadyExists(fileNameAlreadyExists: String) {
		addToExistingFiles(fileNameAlreadyExists)
		view?.showReplaceDialog(listOf(fileNameAlreadyExists), filesForUpload.size)
	}

	private fun clearCloudList(folder: CloudFolderModel) {
		folderListingCache.put(folder, emptyList())
		view?.showCloudNodes(ArrayList())
	}

	fun onRenameCloudNodePressed(cloudNodeModel: CloudNodeModel<*>, newCloudNodeName: String) {
		if (cloudNodeModel is CloudFileModel) {
			renameCloudFile(cloudNodeModel, newCloudNodeName)
		} else {
			renameCloudFolder(cloudNodeModel as CloudFolderModel, newCloudNodeName)
		}
	}

	private fun renameCloudFolder(cloudFolderModel: CloudFolderModel, newCloudFolderName: String) {
		renameFolderUseCase //
			.withFolder(cloudFolderModel.toCloudNode()) //
			.andNewName(newCloudFolderName) //
			.run(object : DefaultResultHandler<ResultRenamed<CloudFolder>>() {
				override fun onSuccess(cloudFolderResultRenamed: ResultRenamed<CloudFolder>) {
					replaceRenamedCloudNodeInView(cloudNodeModelMapper.toModel(cloudFolderResultRenamed))
					view?.closeDialog()
				}
			})
	}

	private fun renameCloudFile(cloudFileModel: CloudFileModel, newCloudFileName: String) {
		renameFileUseCase //
			.withFile(cloudFileModel.toCloudNode()) //
			.andNewName(newCloudFileName) //
			.run(object : DefaultResultHandler<ResultRenamed<CloudFile>>() {
				override fun onSuccess(cloudFileResultRenamed: ResultRenamed<CloudFile>) {
					replaceRenamedCloudNodeInView(cloudNodeModelMapper.toModel(cloudFileResultRenamed))
					view?.closeDialog()
				}
			})
	}

	fun onDeleteCloudNodes(nodes: List<CloudNodeModel<*>>) {
		deleteCloudNode(nodes)
	}

	private fun deleteCloudNode(nodes: List<CloudNodeModel<*>>) {
		view?.showProgress(nodes, ProgressModel(ProgressStateModel.DELETION))
		deleteNodesUseCase //
			.withCloudNodes(cloudNodeModelMapper.fromModels(nodes)) //
			.run(object : DefaultResultHandler<List<CloudNode>>() {
				override fun onSuccess(cloudNodes: List<CloudNode>) {
					deleteCloudNodesInView(cloudNodeModelMapper.toModels(cloudNodes))
				}
			})
	}

	private fun viewFile(cloudFile: CloudFileModel) {
		val lowerFileName = cloudFile.name.lowercase()
		if (lowerFileName.endsWith(".txt") || lowerFileName.endsWith(".md") || lowerFileName.endsWith(".todo")) {
			val intent = Intents.textEditorIntent()
				.withTextFile(cloudFile)
				.build(this)
			startIntent(intent)
		} else if (lowerFileName.endsWith(".pdf")) {
			startIntent(Intents.pdfPreviewIntent().withPdfFile(cloudFile).build(this))
		} else if (isMediaType(cloudFile.name, "video") || isMediaType(cloudFile.name, "audio")) {
			startIntent(Intents.mediaPreviewIntent().withMediaFile(cloudFile).build(this))
		} else if (isImageMediaType(cloudFile.name)) {
			val cloudFileNodes = previewCloudFileNodes
			val imageListKey = imagePreviewLists.put(ImagePreviewFilesStore(cloudFileNodes, cloudFileNodes.indexOf(cloudFile)))
			startIntent(Intents.imagePreviewIntent().withImageListKey(imageListKey))
		} else {
			viewExternalFile(cloudFile)
		}
	}

	// --- thumbnails: fetched one at a time into memory, never written to disk unencrypted

	fun onThumbnailRequested(file: CloudFileModel, size: ThumbnailSize) {
		val request = ThumbnailRequest(file, size)
		if (!thumbnailsAllowedFor(file) || pendingThumbnails.contains(request)) {
			return
		}
		if (size != ThumbnailSize.GRID) {
			enqueueThumbnail(request)
			return
		}
		if (storedThumbnailExecutor.isShutdown) {
			return
		}
		// what is stored shows at once, read and decrypted beside the queue on a few threads; only making a missing one waits in the queue
		storedThumbnailLookups.add(storedThumbnail(request, storedThumbnailScheduler).subscribe({ hit ->
			hit.ifPresent { (storedSize, thumbnail) -> view?.showThumbnail(file, thumbnail, storedSize) }
			if (hit.map { it.first }.orElse(null) != size) {
				enqueueThumbnail(request)
			}
		}, { enqueueThumbnail(request) }))
	}

	private fun enqueueThumbnail(request: ThumbnailRequest) {
		if (pendingThumbnails.contains(request)) {
			return
		}
		pendingThumbnails.addLast(request)
		if (!thumbnailInFlight) {
			loadNextThumbnail()
		}
	}

	/** The list and the grid want different sizes: what was queued for the other one is dropped, the cells ask again. */
	fun onThumbnailSizeChanged() {
		storedThumbnailLookups.clear()
		pendingThumbnails.clear()
	}

	/** The best stored size first; for the list, one made from a stored grid thumbnail rather than downloading again. Emits on the main thread. */
	private fun storedThumbnail(request: ThumbnailRequest, scheduler: Scheduler = Schedulers.io()): Single<Optional<Pair<ThumbnailSize, Bitmap>>> {
		val file = request.file
		return Single.fromCallable {
			Optional.ofNullable(request.size.lookupOrder().firstNotNullOfOrNull { size -> thumbnailCache.get(file, size)?.let { size to it } } ?: listFromGrid(request))
		} //
			.subscribeOn(scheduler) //
			.observeOn(AndroidSchedulers.mainThread())
	}

	private fun listFromGrid(request: ThumbnailRequest): Pair<ThumbnailSize, Bitmap>? {
		if (request.size != ThumbnailSize.LIST) {
			return null
		}
		val grid = thumbnailCache.get(request.file, ThumbnailSize.GRID) ?: return null
		return thumbnailCache.store(request.file, grid, ThumbnailSize.LIST)?.let { ThumbnailSize.LIST to it }
	}

	private fun thumbnailsAllowedFor(file: CloudFileModel): Boolean {
		// videos are read by range, so only images are limited by size
		val eligible = (file.icon == FileIcon.MOVIE && sharedPreferencesHandler.videoThumbnails()) || (file.icon == FileIcon.IMAGE && (file.size ?: 0L) <= ThumbnailCache.MAX_IMAGE_BYTES)
		if (!eligible || thumbnailCache.vaultOf(file) == null) {
			return false
		}
		if (thumbnailCache.vaultOf(file)?.cloud?.type() == CloudType.LOCAL) {
			return true
		}
		return when (sharedPreferencesHandler.thumbnails()) {
			"always" -> true
			"wifi" -> onWifi()
			else -> false
		}
	}

	private fun onWifi(): Boolean {
		val connectivityManager = context().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
		return connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
	}

	private fun loadNextThumbnail() {
		// paused while another screen, such as the player, may need the decoder; resumed() continues
		val request = if (isPaused) null else pendingThumbnails.removeFirstOrNull()
		if (request == null) {
			thumbnailInFlight = false
			return
		}
		thumbnailInFlight = true
		val file = request.file
		// a smaller stored one is shown while the wanted one is made
		thumbnailLoads.add(storedThumbnail(request).subscribe({ hit ->
			val storedSize = hit.map { it.first }.orElse(null)
			hit.ifPresent { (size, thumbnail) -> view?.showThumbnail(file, thumbnail, size) }
			if (storedSize == request.size) {
				loadNextThumbnail()
			} else if (file.icon == FileIcon.MOVIE) {
				extractVideoThumbnail(request)
			} else {
				downloadThumbnail(request)
			}
		}, { loadNextThumbnail() }))
	}

	// the timeout closes the source, which fails a read the extractor is stuck in
	private fun extractVideoThumbnail(request: ThumbnailRequest) {
		val file = request.file
		thumbnailLoads.add(Single.using({ RandomAccessMediaDataSource(vaultMedia.open(file)) }, { source ->
			Single.fromCallable { Optional.ofNullable(vaultMedia.frame(source, request.size.px)?.let { thumbnailCache.store(file, it, request.size) }) }
		}, { it.close() }) //
			.subscribeOn(Schedulers.io()) //
			.timeout(VIDEO_THUMBNAIL_TIMEOUT_SECONDS, TimeUnit.SECONDS) //
			.observeOn(AndroidSchedulers.mainThread()) //
			.subscribe({ thumbnail ->
				if (thumbnail.isPresent) view?.showThumbnail(file, thumbnail.get(), request.size)
				loadNextThumbnail()
			}, { e ->
				Timber.tag("Thumbnails").w(e, "No frame for %s", file.name)
				loadNextThumbnail()
			}))
	}

	private fun downloadThumbnail(request: ThumbnailRequest) {
		val file = request.file
		val sink = ByteArrayOutputStream()
		downloadFilesUseCase //
			.withDownloadFiles(listOf(DownloadFile.Builder().setDownloadFile(file.toCloudNode()).setDataSink(sink).build())) //
			.run(object : DefaultProgressAwareResultHandler<List<CloudFile>, DownloadState>() {
				override fun onSuccess(files: List<CloudFile>) {
					thumbnailLoads.add(Single.fromCallable { Optional.ofNullable(thumbnailCache.decodeAndStore(file, sink.toByteArray(), request.size)) } //
						.subscribeOn(Schedulers.io()) //
						.observeOn(AndroidSchedulers.mainThread()) //
						.subscribe({ thumbnail -> if (thumbnail.isPresent) view?.showThumbnail(file, thumbnail.get(), request.size) }, { e -> Timber.tag("Thumbnails").w(e, "Could not decode %s", file.name) }))
				}

				override fun onError(e: Throwable) {
					Timber.tag("Thumbnails").w(e, "Could not fetch %s", file.name)
				}

				override fun onFinished() {
					loadNextThumbnail()
				}
			})
	}

	private val thumbnailLoads = CompositeDisposable()

	// lookups of stored grid thumbnails: two threads, so a fling does not start a disk read and decryption per cell;
	// dropped on a new listing or a list/grid switch, shut down with the presenter
	private val storedThumbnailExecutor = Executors.newFixedThreadPool(STORED_THUMBNAIL_THREADS) { Thread(it, "StoredThumbnails").apply { isDaemon = true } }
	private val storedThumbnailScheduler = Schedulers.from(storedThumbnailExecutor)
	private val storedThumbnailLookups = CompositeDisposable()

	private data class ThumbnailRequest(val file: CloudFileModel, val size: ThumbnailSize)

	override fun destroyed() {
		cancelDelayedLoading()
		thumbnailLoads.dispose()
		storedThumbnailLookups.dispose()
		storedThumbnailExecutor.shutdownNow()
		streamProbes.dispose()
		pendingThumbnails.clear()
		super.destroyed()
	}

	private fun isImageMediaType(filename: String): Boolean {
		return isMediaType(filename, "image")
	}

	private fun isMediaType(filename: String, mediatype: String): Boolean {
		return (mimeTypes.fromFilename(filename) ?: MimeType.WILDCARD_MIME_TYPE).mediatype == mediatype
	}

	private fun viewExternalFile(cloudFile: CloudFileModel) {
		val viewFileIntent = Intent(Intent.ACTION_VIEW)
		var openFileType = OpenFileType.DEFAULT
		uriToOpenedFile = if (useMicrosoftWorkaround(cloudFile)) {
			openFileType = OpenFileType.MICROSOFT_WORKAROUND
			Uri.fromFile(fileUtil.getLegacyFileForMicrosoftWorkaround(cloudFile))
		} else {
			fileUtil.contentUriFor(cloudFile)
		}
		openedCloudFile = cloudFile
		uriToOpenedFile?.let {
			view?.showProgress(ProgressModel.GENERIC)
			calculateFileHashUseCase //
				.withUri(it) //
				.run(object : DefaultResultHandler<ByteArray>() {
					override fun onSuccess(hash: ByteArray) {
						openedCloudFileMd5 = hash
						viewFileIntent.setDataAndType(it, mimeTypes.fromFilename(cloudFile.name)?.toString())
						viewFileIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
						if (sharedPreferencesHandler.keepUnlockedWhileEditing()) {
							openWritableFileNotification = OpenWritableFileNotification(context(), it)
							openWritableFileNotification?.show()
							val cryptomatorApp = activity().application as CryptomatorApp
							cryptomatorApp.suspendLock()
						}
						try {
							requestActivityResult(ActivityResultCallbacks.openFileFinished(openFileType), viewFileIntent)
						} catch (e: ActivityNotFoundException) {
							view?.showFileTypeNotSupportedDialog(cloudFile)
						}
					}

					override fun onFinished() {
						view?.showProgress(ProgressModel.COMPLETED)
					}
				})
		}
	}

	enum class OpenFileType {
		DEFAULT, MICROSOFT_WORKAROUND
	}

	private fun useMicrosoftWorkaround(cloudFile: CloudFileModel): Boolean {
		return sharedPreferencesHandler.microsoftWorkaround()
				&& cloudFile.name.contains(".")
				&& microsoftExtensions().contains(cloudFile.name.substring(cloudFile.name.lastIndexOf(".") + 1, cloudFile.name.length))
	}

	private fun microsoftExtensions(): Array<out String> {
		return context().resources.getStringArray(R.array.microsoft_extensions);
	}

	@Callback(dispatchResultOkOnly = false)
	fun openFileFinished(result: ActivityResult, openFileType: OpenFileType) {
		try {
			// necessary see https://community.cryptomator.org/t/android-tabelle-nach-upload-unlesbar/6550
			Thread.sleep(500)
		} catch (e: InterruptedException) {
			Timber.tag("BrowseFilesPresenter").e(e, "Failed to sleep after resuming editing, necessary for google office apps")
		}
		if (sharedPreferencesHandler.keepUnlockedWhileEditing()) {
			val cryptomatorApp = activity().application as CryptomatorApp
			cryptomatorApp.unSuspendLock()
		}
		hideWritableNotification()

		context().revokeUriPermission(uriToOpenedFile, Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)

		uriToOpenedFile?.let {
			view?.showProgress(ProgressModel.GENERIC)
			calculateFileHashUseCase //
				.withUri(it) //
				.run(object : DefaultResultHandler<ByteArray>() {
					override fun onSuccess(hashAfterEdit: ByteArray) {
						openedCloudFileMd5?.let { hashBeforeEdit ->
							if (hashAfterEdit.contentEquals(hashBeforeEdit)) {
								Timber.tag("BrowseFilesPresenter").i("Opened app finished, file not changed")
								deleteFileIfMicrosoftWorkaround(openFileType, uriToOpenedFile)
							} else {
								uploadChangedFile(openFileType)
							}
						} ?: deleteFileIfMicrosoftWorkaround(openFileType, uriToOpenedFile)
					}

					override fun onFinished() {
						view?.showProgress(ProgressModel.COMPLETED)
					}

					override fun onError(e: Throwable) {
						if (e is FileNotFoundException) {
							Timber.tag("BrowseFilesPresenter").e(e, "Failed to read back changes, file isn't present anymore")
							Toast.makeText(context(), R.string.error_file_not_found_after_opening_using_3party, Toast.LENGTH_LONG).show()
						} else {
							super.onError(e)
						}
					}
				})
		}
	}

	private fun uploadChangedFile(openFileType: OpenFileType) {
		view?.showUploadDialog(1)
		openedCloudFile?.let { openedCloudFile ->
			openedCloudFile.parent?.let { openedCloudFilesParent ->
				uriToOpenedFile?.let { uriToOpenedFile ->
					uploadFilesUseCase //
						.withParent(openedCloudFilesParent.toCloudNode()) //
						.andFiles(listOf(createUploadFile(openedCloudFile.name, uriToOpenedFile, true))) //
						.run(object : DefaultProgressAwareResultHandler<UploadResult, UploadState>() {
							override fun onProgress(progress: Progress<UploadState>) {
								view?.showProgress(progressModelMapper.toModel(progress))
							}

							override fun onSuccess(result: UploadResult) {
								result.uploaded.forEach { file ->
									addOrUpdateCloudNodeInView(cloudFileModelMapper.toModel(file))
								}
								deleteFileIfMicrosoftWorkaround(openFileType, uriToOpenedFile)
								onFileUploadCompleted()
							}

							override fun onError(e: Throwable) {
								onFileUploadError()
								if (ExceptionUtil.contains(e, CloudNodeAlreadyExistsException::class.java)) {
									ExceptionUtil.extract(e, CloudNodeAlreadyExistsException::class.java).get().message?.let {
										onCloudNodeAlreadyExists(it)
									} ?: super.onError(e)
								} else {
									super.onError(e)
								}
							}
						})
				}
			}
		}
	}

	private fun deleteFileIfMicrosoftWorkaround(openFileType: OpenFileType, uriToOpenedFile: Uri?) {
		if (openFileType == OpenFileType.MICROSOFT_WORKAROUND) {
			uriToOpenedFile?.toFile()?.delete()
		}
	}

	private fun hideWritableNotification() {
		// openWritableFileNotification can not be made serializable because of this, can be null after Activity resumed
		openWritableFileNotification?.hide() ?: OpenWritableFileNotification(context(), Uri.EMPTY).hide()
	}

	private val previewCloudFileNodes: ArrayList<CloudFileModel>
		get() {
			val previewCloudFiles = ArrayList<CloudFileModel>()
			view?.renderedCloudNodes()
				?.filterIsInstance<CloudFileModel>()
				?.filterTo(previewCloudFiles) {
					isImageMediaType(it.name)
				}
			return previewCloudFiles
		}

	private fun shareFiles(shareFiles: List<CloudFileModel>) {
		val shareFilesIntent = Intent(Intent.ACTION_SEND_MULTIPLE)
		shareFilesIntent.type = combinedMimeType(shareFiles).toString()
		shareFilesIntent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, fileUtil.contentUrisFor(shareFiles))
		shareFilesIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
		startIntent(Intent.createChooser(shareFilesIntent, getString(R.string.screen_file_browser_share_intent_chooser_title)))
		disableSelectionMode()
	}

	private fun combinedMimeType(shareFiles: List<CloudFileModel>): MimeType {
		var result: MimeType? = null
		shareFiles.forEach { file ->
			val type = mimeTypes.fromFilename(file.name) ?: MimeType.WILDCARD_MIME_TYPE
			result = result?.combine(type) ?: type
		}
		return result ?: MimeType.WILDCARD_MIME_TYPE
	}

	fun onFileClicked(cloudFile: CloudFileModel) {
		if ((isMediaType(cloudFile.name, "video") || isMediaType(cloudFile.name, "audio")) && thumbnailCache.vaultOf(cloudFile) != null && sharedPreferencesHandler.streamMedia()) {
			streamOrDownload(cloudFile)
		} else {
			readFilesWithProgress(listOf(cloudFile), Intent.ACTION_VIEW)
		}
	}

	private fun streamOrDownload(cloudFile: CloudFileModel) {
		val files = listOf(cloudFile)
		view?.showProgress(files, ProgressModel(progressStateModelMapper.toModel(DownloadState.download(cloudFile.toCloudNode())), 0))
		streamProbes.add(Single.fromCallable { vaultMedia.supportsStreaming(cloudFile) } //
			.subscribeOn(Schedulers.io()) //
			.observeOn(AndroidSchedulers.mainThread()) //
			.subscribe({ streamable ->
				view?.hideProgress(files)
				if (streamable) {
					startIntent(Intents.mediaPreviewIntent().withMediaFile(cloudFile).withStreamed(true).build(this))
				} else {
					readFilesWithProgress(files, Intent.ACTION_VIEW)
				}
			}, {
				view?.hideProgress(files)
				readFilesWithProgress(files, Intent.ACTION_VIEW)
			}))
	}

	private val streamProbes = CompositeDisposable()

	// --- offline copies

	fun isOffline(file: CloudFileModel): Boolean = offlineFiles.isOffline(file)

	fun onKeepOfflineClicked(file: CloudFileModel) {
		val state = progressStateModelMapper.toModel(DownloadState.download(file.toCloudNode()))
		view?.showProgress(file, ProgressModel(state, 0))
		streamProbes.add(Completable.fromAction {
			offlineFiles.keep(file) { progress ->
				if (!progress.isOverallComplete) {
					AndroidSchedulers.mainThread().scheduleDirect { view?.showProgress(file, ProgressModel(state, progress.asPercentage())) }
				}
			}
		} //
			.subscribeOn(Schedulers.io()) //
			.observeOn(AndroidSchedulers.mainThread()) //
			.subscribe({
				view?.hideProgress(file)
				view?.addOrUpdateCloudNode(file)
				view?.showMessage(R.string.screen_file_browser_msg_kept_offline)
			}, { e ->
				view?.hideProgress(file)
				showError(e)
			}))
	}

	fun onRemoveOfflineClicked(file: CloudFileModel) {
		streamProbes.add(Completable.fromAction { offlineFiles.remove(file) } //
			.subscribeOn(Schedulers.io()) //
			.observeOn(AndroidSchedulers.mainThread()) //
			.subscribe({
				view?.addOrUpdateCloudNode(file)
				view?.showMessage(R.string.screen_file_browser_msg_offline_removed)
			}, { e -> showError(e) }))
	}

	fun onShareNodesClicked(nodes: List<CloudNodeModel<*>?>) {
		val filesToShare: MutableList<CloudFileModel> = ArrayList()
		val foldersForRecursiveDirListing: MutableList<CloudFolderModel> = ArrayList()
		nodes.forEach { node ->
			if (node is CloudFileModel) {
				filesToShare.add(node)
			} else if (node is CloudFolderModel) {
				foldersForRecursiveDirListing.add(node)
			}
		}
		collectFolderContentForSharing(foldersForRecursiveDirListing, filesToShare)
		disableSelectionMode()
	}

	private fun collectFolderContentForSharing(folders: List<CloudFolderModel>, filesToShare: List<CloudFileModel>) {
		view?.showProgress(ProgressModel.GENERIC)
		getCloudListRecursiveUseCase //
			.withFolders(cloudFolderModelMapper.fromModels(folders)) //
			.run(object : DefaultResultHandler<CloudNodeRecursiveListing>() {
				override fun onFinished() {
					Timber.tag("BrowseFilesPresenter").d("collectFolderContentForSharing onFinished")
				}

				override fun onSuccess(cloudNodeRecursiveListing: CloudNodeRecursiveListing) {
					Timber.tag("BrowseFilesPresenter").d("cloud node recursive listing")
					prepareSharingOf(cloudNodeRecursiveListing, filesToShare)
				}
			})
	}

	private fun prepareSharingOf(cloudNodeRecursiveListing: CloudNodeRecursiveListing, filesToShare: List<CloudFileModel>) {
		val files: MutableList<CloudFileModel> = ArrayList(filesToShare)
		cloudNodeRecursiveListing.foldersContent.forEach { folderRecursiveListing ->
			files.addAll(prepareFolderContentForSharing(folderRecursiveListing))
		}
		if (files.isEmpty()) {
			view?.showMessage(R.string.screen_file_browser_nothing_to_share)
			view?.closeDialog()
		} else {
			readFiles(files)
		}
	}

	private fun prepareFolderContentForSharing(folderContent: CloudFolderRecursiveListing): List<CloudFileModel> {
		val files: MutableList<CloudFileModel> = ArrayList(cloudFileModelMapper.toModels(folderContent.files))
		folderContent.folders.forEach { folderRecursiveListing ->
			files.addAll(prepareFolderContentForSharing(folderRecursiveListing))
		}
		return files
	}

	fun onShareFolderClicked(cloudFolder: CloudFolderModel?) {
		val nodes = ArrayList<CloudNodeModel<*>?>()
		nodes.add(cloudFolder)
		onShareNodesClicked(nodes)
	}

	fun onShareFileClicked(cloudFile: CloudFileModel) {
		readFilesWithProgress(listOf(cloudFile), Intent.ACTION_SEND)
	}

	private fun moveCloudFile(targetFolder: CloudFolderModel, sourceFiles: List<CloudFileModel>) {
		view?.showProgress(sourceFiles, ProgressModel(ProgressStateModel.MOVING))
		moveFilesUseCase //
			.withParent(targetFolder.toCloudNode()) //
			.andSourceFiles(cloudFileModelMapper.fromModels(sourceFiles)) //
			.run(object : DefaultResultHandler<List<CloudFile>>() {
				override fun onSuccess(cloudFiles: List<CloudFile>) {
					folderListingCache.invalidate(targetFolder)
					deleteCloudNodesInView(sourceFiles)
				}
			})
	}

	private fun moveCloudFolder(targetFolder: CloudFolderModel, sourceFolders: List<CloudFolderModel>) {
		view?.showProgress(sourceFolders, ProgressModel(ProgressStateModel.MOVING))
		moveFoldersUseCase //
			.withParent(targetFolder.toCloudNode()) //
			.andSourceFolders(cloudFolderModelMapper.fromModels(sourceFolders)) //
			.run(object : DefaultResultHandler<List<CloudFolder>>() {
				override fun onSuccess(cloudFolder: List<CloudFolder>) {
					folderListingCache.invalidate(targetFolder)
					deleteCloudNodesInView(sourceFolders)
				}
			})
	}

	private fun prepareSelectedFilesForUpload(fileUris: List<Uri>) {
		filesForUpload = HashMap()
		existingFilesForUpload = HashMap()
		fileUris.forEach { uri ->
			contentResolverUtil.fileName(uri)?.let {
				filesForUpload[it] = createUploadFile(it, uri, false)
			}
		}
		checkForExistingFilesOrUploadFiles()
	}

	private fun checkForExistingFilesOrUploadFiles() {
		view?.let {
			if (hasUsedFileNamesAtLocation(it.renderedCloudNodes())) {
				it.showReplaceDialog(ArrayList(existingFilesForUpload.keys), filesForUpload.size)
			} else {
				uploadFiles(filesForUpload, emptyMap())
			}
		}
	}

	private fun uploadFiles(nonReplacing: Map<String, UploadFile>, replacing: Map<String, UploadFile>) {
		if (nonReplacing.size + replacing.size == 0) {
			return
		}
		view?.showUploadDialog(nonReplacing.size + replacing.size)
		val filesReadyForUpload: MutableList<UploadFile> = ArrayList()
		filesReadyForUpload.addAll(nonReplacing.values)
		filesReadyForUpload.addAll(replacing.values)
		uploadFiles(filesReadyForUpload)
	}

	private fun hasUsedFileNamesAtLocation(currentCloudNodes: List<CloudNodeModel<*>>): Boolean {
		currentCloudNodes
			.filter { filesForUpload.containsKey(it.name) }
			.forEach {
				if (it is CloudFileModel) {
					addToExistingFiles(it.name)
				} else {
					// remove file when name is used by a folder
					filesForUpload.remove(it.name)
				}
			}
		return existingFilesForUpload.isNotEmpty()
	}

	private fun addToExistingFiles(nodeName: String) {
		existingFilesForUpload[nodeName] = replacingUploadFile(nodeName)
	}

	private fun replacingUploadFile(nodeName: String): UploadFile {
		return UploadFile.aCopyOf( //
			filesForUpload[nodeName]
		) //
			.thatIsReplacing(true) //
			.build()
	}

	fun uploadFilesAndReplaceExistingFiles() {
		differencesOfUploadAndExistingFiles()
		uploadFiles(filesForUpload, existingFilesForUpload)
	}

	fun uploadFilesAndSkipExistingFiles() {
		differencesOfUploadAndExistingFiles()
		uploadFiles(filesForUpload, emptyMap())
	}

	private fun onFileUploadCompleted() {
		view?.showProgress(ProgressModel.COMPLETED)
		uploadLocation = null
	}

	private fun onFileUploadError() {
		view?.closeDialog()
	}

	private fun differencesOfUploadAndExistingFiles() {
		filesForUpload.keys.removeAll(existingFilesForUpload.keys)
	}

	fun onFolderChosen(chosenFolder: CloudFolderModel?) {
		if (view?.hasExcludedFolder() == true) {
			view?.showMessage(context().getString(R.string.error_file_or_folder_exists))
		} else {
			finishWithResult(chosenFolder)
		}
	}

	fun onFileChosen(cloudFile: CloudFileModel?) {
		finishWithResult(cloudFile)
	}

	fun onFolderClicked(cloudFolderModel: CloudFolderModel) {
		unsubscribeAll()
		// the fragment keeps its views in the back stack, so a shown indicator would still spin after Back
		hideLoading()
		view?.navigateTo(cloudFolderModel)
	}

	fun onExportFileClicked(cloudFile: CloudFileModel, trigger: ExportOperation) {
		exportFileToUserSelectedLocation(cloudFile, trigger)
	}

	fun onExportNodesClicked(selectedCloudFiles: ArrayList<CloudNodeModel<*>>, trigger: ExportOperation) {
		exportNodesToUserSelectedLocation(selectedCloudFiles, trigger)
	}

	private fun exportFileToUserSelectedLocation(fileToExport: CloudFileModel, exportOperation: ExportOperation) {
		val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
		intent.addCategory(Intent.CATEGORY_OPENABLE)
		intent.type = "*/*"
		intent.putExtra(Intent.EXTRA_TITLE, fileToExport.name)
		requestActivityResult(ActivityResultCallbacks.exportFileToUserSelectedLocation(fileToExport, exportOperation), intent)
	}

	private fun exportNodesToUserSelectedLocation(nodesToExport: ArrayList<CloudNodeModel<*>>, exportOperation: ExportOperation) {
		try {
			requestActivityResult( //
				ActivityResultCallbacks.pickedLocalStorageLocationForBrowsingFiles(nodesToExport, exportOperation),  //
				Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
			)
		} catch (exception: ActivityNotFoundException) {
			Toast //
				.makeText( //
					activity().applicationContext,  //
					context().getText(R.string.screen_cloud_local_error_no_content_provider),  //
					Toast.LENGTH_SHORT
				) //
				.show()
			Timber.tag("BrowseFilesPresenter").e(exception, "Export file: No ContentProvider on system")
		}
	}

	@Callback
	fun pickedLocalStorageLocationForBrowsingFiles(
		result: ActivityResult,  //
		nodesToExport: ArrayList<CloudNodeModel<*>>,  //
		exportOperation: ExportOperation
	) {
		val pickedLocalStorageLocation = DocumentsContract.buildChildDocumentsUriUsingTree( //
			Uri.parse(result.intent().data.toString()),  //
			DocumentsContract.getTreeDocumentId( //
				Uri.parse(result.intent().data.toString())
			)
		)
		collectNodesToExport(
			pickedLocalStorageLocation,  //
			exportOperation,  //
			nodesToExport
		)
		disableSelectionMode()
	}

	private fun collectNodesToExport(
		parentUri: Uri,  //
		exportOperation: ExportOperation,  //
		nodesToExport: List<CloudNodeModel<*>>
	) {
		val filesToExport: MutableList<CloudFileModel> = ArrayList()
		val foldersForRecursiveDirListing: MutableList<CloudFolderModel> = ArrayList()
		nodesToExport.forEach { node ->
			if (node is CloudFileModel) {
				filesToExport.add(node)
			} else {
				foldersForRecursiveDirListing.add(node as CloudFolderModel)
			}
		}
		collectFolderContentForExport(parentUri, exportOperation, foldersForRecursiveDirListing, filesToExport)
	}

	private fun collectFolderContentForExport(
		parentUri: Uri, exportOperation: ExportOperation, folders: List<CloudFolderModel>,  //
		filesToExport: List<CloudFileModel>
	) {
		view?.showProgress(ProgressModel.GENERIC)
		getCloudListRecursiveUseCase //
			.withFolders(cloudFolderModelMapper.fromModels(folders)) //
			.run(object : DefaultResultHandler<CloudNodeRecursiveListing>() {
				override fun onFinished() {
					Timber.tag("BrowseFilesPresenter").d("collectFolderContentForExport onFinished")
				}

				override fun onSuccess(cloudNodeRecursiveListing: CloudNodeRecursiveListing) {
					Timber.tag("BrowseFilesPresenter").d("cloud node recursive listing")
					prepareExportingOf(parentUri, exportOperation, filesToExport, cloudNodeRecursiveListing)
				}
			})
	}

	private fun prepareExportingOf(parentUri: Uri, exportOperation: ExportOperation, filesToExport: List<CloudFileModel>, cloudNodeRecursiveListing: CloudNodeRecursiveListing) {
		view?.showProgress(ProgressModel.GENERIC)
		downloadFiles = ArrayList()
		prepareDownloadFilesUseCase
			.withFilesToExport(cloudFileModelMapper.fromModels(filesToExport))
			.andParentUri(parentUri)
			.andCloudNodeRecursiveListing(cloudNodeRecursiveListing)
			.run(object : DefaultResultHandler<List<DownloadFile>>() {
				override fun onSuccess(prepareDownloadFiles: List<DownloadFile>) {
					view?.showProgress(ProgressModel.COMPLETED)
					downloadFiles = prepareDownloadFiles.toMutableList()
					if (downloadFiles.isEmpty()) {
						view?.showMessage(R.string.screen_file_browser_nothing_to_export)
						view?.closeDialog()
					} else {
						export(exportOperation, downloadFiles)
					}
				}

				override fun onError(e: Throwable) {
					view?.showProgress(ProgressModel.COMPLETED)
					showError(e)
					disableSelectionMode()
					throw FatalBackendException(e)
				}
			})
	}

	private fun export(exportOperation: ExportOperation, downloadFiles: MutableList<DownloadFile>) {
		exportOperation.export(this, downloadFiles)
	}

	@Callback
	fun exportFileToUserSelectedLocation(result: ActivityResult, fileToExport: CloudFileModel, exportOperation: ExportOperation) {
		try {
			val downloadFile = DownloadFile.Builder() //
				.setDownloadFile(fileToExport.toCloudNode()) //
				.setDataSink(contentResolverUtil.openOutputStream(Uri.parse(result.intent().dataString))) //
				.build()
			exportOperation.export(this, listOf(downloadFile))
		} catch (e: FileNotFoundException) {
			showError(e)
		}
	}

	fun onUploadFilesClicked(folder: CloudFolderModel) {
		uploadLocation = folder
		var intent = Intent(Intent.ACTION_GET_CONTENT)
		intent.addCategory(Intent.CATEGORY_OPENABLE)
		intent.type = "*/*"
		intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
		intent = Intent.createChooser(intent, context().getString(R.string.screen_file_browser_upload_files_chooser_title))
		requestActivityResult(ActivityResultCallbacks.selectedFiles(), intent)
	}

	fun onUploadCanceled() {
		uploadFilesUseCase.cancel()
	}

	@Callback
	fun selectedFiles(result: ActivityResult) {
		val fileUris = getFileUrisFromIntent(result.intent())
		prepareSelectedFilesForUpload(fileUris)
	}

	private fun getFileUrisFromIntent(intent: Intent): List<Uri> {
		val fileUris: MutableList<Uri> = ArrayList()
		intent.clipData?.let {
			(0 until it.itemCount).forEach { i ->
				fileUris.add(it.getItemAt(i).uri)
			}
		} ?: intent.data?.let {
			fileUris.add(it)
		}
		return fileUris
	}

	private fun moveIntentFor(parent: CloudFolderModel, sourceNodes: List<CloudNodeModel<*>>): IntentBuilder {
		val foldersToMove = nodesFor(sourceNodes, CloudFolderModel::class) as List<CloudFolderModel>
		return Intents.browseFilesIntent() //
			.withTitle(effectiveMoveTitle()) //
			.withFolder(parent) //
			.withChooseCloudNodeSettings( //
				ChooseCloudNodeSettings.chooseCloudNodeSettings() //
					.withMovingNodes(sourceNodes[0].name, sourceNodes.size) //
					.withButtonText(context().getString(R.string.screen_file_browser_move_button_text)) //
					.withNavigationMode(ChooseCloudNodeSettings.NavigationMode.MOVE_CLOUD_NODE) //
					.withExtraToolbarIcon(R.drawable.ic_clear) //
					.selectingFoldersNotContaining(sourceNodes.map { node -> node.name }) //
					.excludingFolder(if (foldersToMove.isEmpty()) null else foldersToMove) //
					.build()
			)
	}

	private fun effectiveMoveTitle(): String {
		return if (intent.folder().name.isEmpty()) //
			intent.title() else  //
			intent.folder().name
	}

	private fun nodesFor(nodes: List<CloudNodeModel<*>>, nodeTypeClass: KClass<out CloudNodeModel<*>>): List<CloudNodeModel<*>> {
		return nodes.filter { node -> nodeTypeClass.isInstance(node) }
	}

	fun onMoveNodeClicked(parent: CloudFolderModel, nodeToMove: CloudNodeModel<*>) {
		val cloudNodeModels = ArrayList<CloudNodeModel<*>>()
		cloudNodeModels.add(nodeToMove)
		onMoveNodesClicked(parent, cloudNodeModels)
	}

	fun onMoveNodesClicked(parent: CloudFolderModel, nodesToMove: ArrayList<CloudNodeModel<*>>) {
		requestActivityResult(
			ActivityResultCallbacks.moveNodes(nodesToMove),  //
			moveIntentFor(parent, nodesToMove)
		)
	}

	@Callback
	fun moveNodes(result: ActivityResult, nodesToMove: ArrayList<CloudNodeModel<*>>) {
		setRefreshOnBackPressEnabled(enableRefreshOnBackpressSupplier.setInAction(true))
		val targetFolder = result.getSingleResult(CloudFolderModel::class.java)
		moveCloudFile(targetFolder, nodesFor(nodesToMove, CloudFileModel::class) as List<CloudFileModel>)
		moveCloudFolder(targetFolder, nodesFor(nodesToMove, CloudFolderModel::class) as List<CloudFolderModel>)
		disableSelectionMode()
	}

	fun disableSelectionMode() {
		setRefreshOnBackPressEnabled(enableRefreshOnBackpressSupplier.setInSelectionMode(false))
		view?.disableSelectionMode()
	}

	fun onCreateNewTextFileClicked() {
		view?.showDialog(FileNameDialog())
	}

	fun onOpenWithTextFileClicked(textFile: CloudFileModel, newlyCreated: Boolean, internalEditor: Boolean) {
		val decryptData = downloadFileUtil.createDecryptedDataFor(this, textFile)
		downloadFilesUseCase //
			.withDownloadFiles( //
				listOf(
					DownloadFile.Builder() //
						.setDownloadFile(textFile.toCloudNode()) //
						.setDataSink(decryptData) //
						.build()
				)
			) //
			.run(object : DefaultProgressAwareResultHandler<List<CloudFile>, DownloadState>() {
				override fun onProgress(progress: Progress<DownloadState>) {
					if (!newlyCreated) {
						view?.showProgress(textFile, progressModelMapper.toModel(progress))
					}
				}

				override fun onSuccess(files: List<CloudFile>) {
					if (!newlyCreated) {
						view?.hideProgress(textFile)
					}
					if (internalEditor) {
						val editorIntent = Intents.textEditorIntent()
							.withTextFile(textFile)
							.build(this@BrowseFilesPresenter)
						startIntent(editorIntent)
					} else {
						viewExternalFile(textFile)
					}
				}

				override fun onError(e: Throwable) {
					super.onError(e)
					view?.hideProgress(textFile)
				}
			})
	}

	fun onCreateNewTextFileClicked(parent: CloudFolderModel, fileName: String) {
		view?.showProgress(ProgressModel(ProgressStateModel.CREATING_TEXT_FILE))
		val tmpFileUri = fileCacheUtils.tmpFile().empty().create()
		uploadFilesUseCase //
			.withParent(parent.toCloudNode()) //
			.andFiles(listOf(createUploadFile(fileName, tmpFileUri, false))) //
			.run(object : DefaultProgressAwareResultHandler<UploadResult, UploadState>() {
				override fun onSuccess(result: UploadResult) {
					val cloudFileModel = cloudFileModelMapper.toModel(result.uploaded[0])
					addOrUpdateCloudNodeInView(cloudFileModel)
					onOpenWithTextFileClicked(cloudFileModel, newlyCreated = true, internalEditor = true)
					view?.closeDialog()
				}
			})
	}

	private fun createUploadFile(fileName: String, uri: Uri, replacing: Boolean): UploadFile {
		return UploadFile.anUploadFile() //
			.withFileName(fileName) //
			.withDataSource(UriBasedDataSource.from(uri)) //
			.thatIsReplacing(replacing) //
			.build()
	}

	fun onFolderRedisplayed(folder: CloudFolderModel) {
		view?.updateTitle(folder)
	}

	fun onAddContentClicked() {
		view?.showAddContentDialog()
	}

	fun onNodeSettingsClicked(node: CloudNodeModel<*>) {
		view?.showNodeSettingsDialog(node)
	}

	fun onSelectionModeActivated() {
		setRefreshOnBackPressEnabled(enableRefreshOnBackpressSupplier.setInSelectionMode(true))
		view?.enableSelectionMode()
	}

	fun onSelectedNodesChanged(selectedNodes: Int) {
		if (selectedNodes == 0) {
			view?.disableGeneralSelectionActions()
		} else {
			view?.enableGeneralSelectionActions()
		}
		view?.updateSelectionTitle(selectedNodes)
	}

	fun onFolderReloadContent(folder: CloudFolderModel) {
		if (!resumedAfterAuthentication) {
			getCloudList(folder)
		}
	}

	fun onExportFolderClicked(cloudFolder: CloudFolderModel, exportTriggeredByUser: ExportOperation) {
		val nodes = ArrayList<CloudNodeModel<*>>()
		nodes.add(cloudFolder)
		onExportNodesClicked(nodes, exportTriggeredByUser)
	}

	fun exportNodesCanceled() {
		downloadFilesUseCase.unsubscribe()
		view?.closeDialog()
	}

	fun invalidateOptionsMenu() {
		activity().invalidateOptionsMenu()
	}

	interface ExportOperation : Serializable {

		fun export(presenter: BrowseFilesPresenter, downloadFiles: List<DownloadFile>)

	}

	private val enableRefreshOnBackpressSupplier = RefreshSupplier()

	class RefreshSupplier : Supplier<Boolean> {

		private var inSelectionMode = false
		private var inAction = false
		fun setInAction(inAction: Boolean): RefreshSupplier {
			this.inAction = inAction
			return this
		}

		fun setInSelectionMode(inSelectionMode: Boolean): RefreshSupplier {
			this.inSelectionMode = inSelectionMode
			return this
		}

		override fun get(): Boolean {
			return !(inSelectionMode || inAction)
		}
	}

	companion object {

		private const val VIDEO_THUMBNAIL_TIMEOUT_SECONDS = 30L
		private const val STORED_THUMBNAIL_THREADS = 2
		private const val LOADING_INDICATOR_DELAY_MILLIS = 500L

		const val OPEN_FILE_FINISHED = 12

		val EXPORT_AFTER_APP_CHOOSER: ExportOperation = object : ExportOperation {
			override fun export(presenter: BrowseFilesPresenter, downloadFiles: List<DownloadFile>) {
				presenter.copyFile(downloadFiles)
			}
		}
		val EXPORT_TRIGGERED_BY_USER: ExportOperation = object : ExportOperation {
			override fun export(presenter: BrowseFilesPresenter, downloadFiles: List<DownloadFile>) {
				presenter.exportFile(downloadFiles)
			}
		}
	}

	init {
		unsubscribeOnDestroy( //
			getCloudListUseCase,  //
			createFolderUseCase,  //
			downloadFilesUseCase,  //
			deleteNodesUseCase,  //
			uploadFilesUseCase,  //
			renameFileUseCase,  //
			renameFolderUseCase,  //
			copyDataUseCase,  //
			moveFilesUseCase,  //
			moveFoldersUseCase, //
			getDecryptedCloudForVaultUseCase, //
			calculateFileHashUseCase, //
			prepareDownloadFilesUseCase
		)
		this.authenticationExceptionHandler = authenticationExceptionHandler
	}
}
