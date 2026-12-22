package org.cryptomator.presentation.ui.fragment

import android.annotation.SuppressLint
import android.os.Bundle
import android.text.TextUtils
import android.view.View
import android.view.View.GONE
import android.view.View.VISIBLE
import android.widget.RelativeLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.cryptomator.domain.CloudNode
import org.cryptomator.generator.Fragment
import org.cryptomator.presentation.R
import org.cryptomator.presentation.R.dimen.global_padding
import org.cryptomator.presentation.databinding.FragmentBrowseFilesBinding
import org.cryptomator.presentation.intent.ChooseCloudNodeSettings
import org.cryptomator.presentation.intent.ChooseCloudNodeSettings.NavigationMode.BROWSE_FILES
import org.cryptomator.presentation.intent.ChooseCloudNodeSettings.NavigationMode.SELECT_ITEMS
import org.cryptomator.presentation.intent.ChooseCloudNodeSettings.SelectionMode.FILES_ONLY
import org.cryptomator.presentation.intent.ChooseCloudNodeSettings.SelectionMode.FOLDERS_ONLY
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.CloudFolderModel
import org.cryptomator.presentation.model.CloudNodeModel
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.presenter.BrowseFilesPresenter
import org.cryptomator.presentation.ui.adapter.BrowseFilesAdapter
import org.cryptomator.presentation.ui.adapter.BrowseFilesLayout
import org.cryptomator.presentation.ui.adapter.FirstVisibleItem
import org.cryptomator.presentation.ui.bottomsheet.VaultContentActionBottomSheet
import org.cryptomator.presentation.ui.layout.FittedText
import org.cryptomator.presentation.util.FittingText
import org.cryptomator.presentation.util.ResourceHelper.Companion.getPixelOffset
import org.cryptomator.presentation.util.ThumbnailSize
import org.cryptomator.util.SharedPreferencesHandler
import java.util.Optional
import javax.inject.Inject
import android.graphics.Bitmap

@Fragment
class BrowseFilesFragment : BaseFragment<FragmentBrowseFilesBinding>(FragmentBrowseFilesBinding::inflate) {

	@Inject
	lateinit var cloudNodesAdapter: BrowseFilesAdapter

	@Inject
	lateinit var browseFilesPresenter: BrowseFilesPresenter

	@Inject
	lateinit var sharedPreferencesHandler: SharedPreferencesHandler

	private var navigationMode: ChooseCloudNodeSettings.NavigationMode? = null

	private var filterText: String = ""

	// one per fragment: setupView runs again on every return from the back stack, on the same kept binding
	private val moveTextFit by lazy { FittedText(binding.chooseLocationLayout.extraText) }

	var folder: CloudFolderModel
		get() = requireArguments().getSerializable(ARG_FOLDER) as CloudFolderModel
		set(updatedFolder) {
			arguments?.putSerializable(ARG_FOLDER, updatedFolder)
		}

	private val chooseCloudNodeSettings: ChooseCloudNodeSettings?
		get() = requireArguments().getSerializable(ARG_CHOOSE_CLOUD_NODE_SETTINGS) as ChooseCloudNodeSettings?

	private val refreshListener = SwipeRefreshLayout.OnRefreshListener { browseFilesPresenter.onRefreshTriggered(folder) }

	private val nodeClickListener = object : BrowseFilesAdapter.ItemClickListener {
		override fun onThumbnailRequested(file: CloudFileModel, size: ThumbnailSize) {
			browseFilesPresenter.onThumbnailRequested(file, size)
		}

		override fun onFolderClicked(cloudFolderModel: CloudFolderModel) {
			browseFilesPresenter.onFolderClicked(cloudFolderModel)
			filterText = ""
			browseFilesPresenter.invalidateOptionsMenu()
		}

		override fun onFileClicked(cloudNodeModel: CloudFileModel) {
			if (fileCanBeChosen(cloudNodeModel)) {
				browseFilesPresenter.onFileChosen(cloudNodeModel)
			} else {
				browseFilesPresenter.onFileClicked(cloudNodeModel)
			}
		}

		override fun onNodeSettingsClicked(cloudNodeModel: CloudNodeModel<*>) {
			browseFilesPresenter.onNodeSettingsClicked(cloudNodeModel)
		}

		override fun onNodeLongClicked() {
			browseFilesPresenter.onSelectionModeActivated()
		}

		override fun onSelectedNodesChanged(selectedNodes: Int) {
			browseFilesPresenter.onSelectedNodesChanged(selectedNodes)
		}
	}

	val selectedCloudNodes: List<CloudNodeModel<*>>
		get() = cloudNodesAdapter.selectedCloudNodes()

	override fun setupView() {
		setupNavigationMode()

		binding.floatingActionButton.floatingActionButton.contentDescription = VaultContentActionBottomSheet.title(requireContext(), folder)
		binding.floatingActionButton.floatingActionButton.setOnClickListener { browseFilesPresenter.onAddContentClicked() }
		binding.chooseLocationLayout.chooseLocationButton.setOnClickListener { browseFilesPresenter.onFolderChosen(folder) }

		binding.swipeRefreshLayout.setColorSchemeColors(ContextCompat.getColor(context(), R.color.colorPrimary))
		binding.swipeRefreshLayout.setOnRefreshListener(refreshListener)

		cloudNodesAdapter.setCallback(nodeClickListener)
		cloudNodesAdapter.setChooseCloudNodeSettings(chooseCloudNodeSettings)
		navigationMode?.let { cloudNodesAdapter.updateNavigationMode(it) }

		BrowseFilesLayout.apply(binding.recyclerViewLayout.recyclerView, binding.swipeRefreshLayout, cloudNodesAdapter, showsGrid())
		binding.recyclerViewLayout.recyclerView.adapter = cloudNodesAdapter
		binding.recyclerViewLayout.recyclerView.setHasFixedSize(true)
		binding.recyclerViewLayout.recyclerView.clipToPadding = false

		browseFilesPresenter.onFolderRedisplayed(folder)

		when {
			!hasCloudNodeSettings() -> setupViewForBrowseFilesMode()
			isSelectionMode(FOLDERS_ONLY) -> setupViewForFolderSelection()
			isSelectionMode(FILES_ONLY) -> setupViewForFilesSelection()
			isNavigationMode(SELECT_ITEMS) -> setupViewForNodeSelectionMode()
		}
	}

	private fun isNavigationMode(navigationMode: ChooseCloudNodeSettings.NavigationMode): Boolean = this.navigationMode == navigationMode

	private fun setupNavigationMode() {
		navigationMode = if (hasCloudNodeSettings()) {
			chooseCloudNodeSettings?.navigationMode()
		} else {
			BROWSE_FILES
		}
	}

	private fun setupViewForBrowseFilesMode() {
		showFloatingActionButton()
		binding.swipeRefreshLayout.isEnabled = true
	}

	private fun setupViewForNodeSelectionMode() {
		hideFloatingActionButton()
		disableSwipeRefresh()
	}

	private fun disableSwipeRefresh() {
		binding.swipeRefreshLayout.isRefreshing = false
		binding.swipeRefreshLayout.isEnabled = false
	}

	private fun setupViewForFilesSelection() {
		binding.chooseLocationLayout.extraTextAndButtonLayout.visibility = VISIBLE
		binding.chooseLocationLayout.chooseLocationButton.visibility = GONE
		binding.chooseLocationLayout.extraText.text = chooseCloudNodeSettings?.extraText()
		val layoutParams = binding.chooseLocationLayout.extraText.layoutParams as RelativeLayout.LayoutParams
		layoutParams.addRule(RelativeLayout.CENTER_HORIZONTAL)
		binding.chooseLocationLayout.extraText.layoutParams = layoutParams
		disableSwipeRefresh()
	}

	private fun setupViewForFolderSelection() {
		binding.chooseLocationLayout.extraTextAndButtonLayout.visibility = VISIBLE
		binding.chooseLocationLayout.chooseLocationButton.visibility = VISIBLE
		binding.chooseLocationLayout.chooseLocationButton.text = chooseCloudNodeSettings?.buttonText()
		binding.chooseLocationLayout.extraText.setPadding(getPixelOffset(global_padding), 0, 0, 0)
		val settings = chooseCloudNodeSettings
		val movingNodeName = settings?.movingNodeName()
		if (settings != null && movingNodeName != null && settings.movingNodeCount() > 0) {
			showMoveText(movingNodeName, settings.movingNodeCount())
		} else {
			binding.chooseLocationLayout.extraText.text = settings?.extraText()
		}
		disableSwipeRefresh()
	}

	// one item by its name, shortened in the middle in code when it does not fit on the line; several items by their number
	private fun showMoveText(movingNodeName: String, movingNodeCount: Int) {
		val extraText = binding.chooseLocationLayout.extraText
		// never TextView's middle ellipsis (see FittingText); the view cuts at the end only as a last resort
		extraText.ellipsize = TextUtils.TruncateAt.END
		// the whole room up to the button, the text at its start edge in both directions; the fit is measured against that room
		extraText.layoutParams = (extraText.layoutParams as RelativeLayout.LayoutParams).apply { width = RelativeLayout.LayoutParams.MATCH_PARENT }
		extraText.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
		if (movingNodeCount > 1) {
			extraText.text = resources.getQuantityString(R.plurals.screen_file_browser_move_items_count, movingNodeCount, movingNodeCount)
			return
		}
		// the platform's middle cut: no filler characters, clusters kept whole; "" means not even "…" and one character fit,
		// then the view cuts the full name at the end
		moveTextFit.set { paint, width ->
			FittingText.cutToFit(
				width,
				{ available -> TextUtils.ellipsize(movingNodeName, paint, available, TextUtils.TruncateAt.MIDDLE) },
				{ text -> paint.measureText(text, 0, text.length) }
			).ifEmpty { movingNodeName }
		}
	}

	/** Moves the keyboard focus to the file list. */
	fun focusList() {
		binding.recyclerViewLayout.recyclerView.requestFocus()
	}

	@SuppressLint("RestrictedApi") // Due to bug https://stackoverflow.com/questions/50343634/android-p-visibilityawareimagebutton-setvisibility-can-only-be-called-from-the-s
	private fun showFloatingActionButton() {
		binding.floatingActionButton.floatingActionButton.visibility = VISIBLE
	}

	@SuppressLint("RestrictedApi") // Due to bug https://stackoverflow.com/questions/50343634/android-p-visibilityawareimagebutton-setvisibility-can-only-be-called-from-the-s
	private fun hideFloatingActionButton() {
		binding.floatingActionButton.floatingActionButton.visibility = GONE
	}

	override fun loadContent() {
		browseFilesPresenter.onFolderDisplayed(folder)
	}

	override fun loadContentSilent() {
		browseFilesPresenter.onFolderReloadContent(folder)
	}

	fun show(nodes: List<CloudNodeModel<*>>?) {
		cloudNodesAdapter.clear()
		cloudNodesAdapter.addAll(cloudNodesAdapter.filterNodes(nodes, filterText))
		updateEmptyFolderHint()
	}

	fun showProgress(nodes: List<CloudNodeModel<*>>?, progress: ProgressModel?) {
		nodes?.forEach { node ->
			showProgress(node, progress)
		}
	}

	fun showProgress(node: CloudNodeModel<*>?, progress: ProgressModel?) {
		val viewHolder = viewHolderFor(node)
		if (viewHolder.isPresent) {
			viewHolder.get().showProgress(progress)
		} else {
			node?.progress = progress
			node?.let { addOrUpdate(it) }
		}
	}

	fun hideProgress(nodes: List<CloudNodeModel<*>>?) {
		nodes?.forEach { node ->
			hideProgress(node)
		}
	}

	fun hideProgress(cloudNode: CloudNodeModel<*>?) {
		val viewHolder = viewHolderFor(cloudNode)
		if (viewHolder.isPresent) {
			viewHolder.get().hideProgress()
		} else {
			cloudNode?.progress = ProgressModel.COMPLETED
			cloudNode?.let { addOrUpdate(it) }
		}
	}

	fun selectAllItems() {
		val hasUnSelectedNode = cloudNodesAdapter.hasUnSelectedNode()
		cloudNodesAdapter.renderedCloudNodes().forEach { node ->
			selectNode(node, hasUnSelectedNode)
		}
	}

	private fun selectNode(node: CloudNodeModel<*>, selected: Boolean) {
		val viewHolder = viewHolderFor(node)
		if (viewHolder.isPresent) {
			viewHolder.get().selectNode(selected)
		} else {
			node.isSelected = selected
			addOrUpdate(node)
		}
	}

	fun remove(cloudNode: List<CloudNodeModel<*>>?) {
		keepingFirstVisibleItem { cloudNodesAdapter.deleteItems(cloudNode) }
		updateEmptyFolderHint()
	}

	fun showThumbnail(file: CloudFileModel, thumbnail: Bitmap, size: ThumbnailSize) {
		cloudNodesAdapter.boundHoldersOf(file).forEach { it.showThumbnail(thumbnail, size) }
	}

	/** Grid in the browser when the user chose it; choosers always list. */
	private fun showsGrid(): Boolean = !hasCloudNodeSettings() && sharedPreferencesHandler.browseFilesAsGrid()

	/** Switches the app-wide setting between list and grid; the item at the top stays at the top. */
	fun switchListOrGrid() {
		sharedPreferencesHandler.setBrowseFilesAsGrid(!sharedPreferencesHandler.browseFilesAsGrid())
		browseFilesPresenter.onThumbnailSizeChanged()
		BrowseFilesLayout.apply(binding.recyclerViewLayout.recyclerView, binding.swipeRefreshLayout, cloudNodesAdapter, showsGrid(), keepFirstVisible = true)
	}

	private fun viewHolderFor(nodeModel: CloudNodeModel<*>?): Optional<BrowseFilesAdapter.NodeViewHolder> {
		val positionOf = cloudNodesAdapter.positionOf(nodeModel)
		return Optional.ofNullable(binding.recyclerViewLayout.recyclerView.findViewHolderForAdapterPosition(positionOf) as? BrowseFilesAdapter.NodeViewHolder)
	}

	fun replaceRenamedCloudFile(cloudFile: CloudNodeModel<out CloudNode>) {
		cloudNodesAdapter.replaceRenamedCloudFile(cloudFile)
	}

	// the pull-to-refresh circle only follows the finger; the loading itself shows in loading_indicator
	fun showLoading(loading: Boolean?) {
		loading ?: return
		binding.swipeRefreshLayout.isRefreshing = false
		val indicator = binding.loadingIndicator
		val duration = resources.getInteger(android.R.integer.config_shortAnimTime).toLong()
		indicator.animate().cancel()
		if (loading) {
			if (indicator.visibility != VISIBLE) {
				// centred on the screen, not on the area below the toolbar
				val parent = indicator.parent as View
				val parentTop = IntArray(2).also { parent.getLocationInWindow(it) }[1]
				indicator.translationY = requireActivity().window.decorView.height / 2f - (parentTop + parent.height / 2f)
				indicator.alpha = 0f
				indicator.scaleX = 0.5f
				indicator.scaleY = 0.5f
				indicator.visibility = VISIBLE
			}
			indicator.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(duration)
		} else if (indicator.visibility == VISIBLE) {
			indicator.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f).setDuration(duration).withEndAction { indicator.visibility = GONE }
		}
	}

	fun addOrUpdate(cloudNode: CloudNodeModel<*>) {
		keepingFirstVisibleItem { cloudNodesAdapter.addOrReplaceCloudNode(cloudNode) }
		updateEmptyFolderHint()
	}

	/**
	 * Inserts or removes items with [change] so that the item that was first visible stays in the first visible row at
	 * the same offset, and the view at the top of the folder stays at the top. Left alone, RecyclerView keeps a cell
	 * that was on screen in place: the grid one that is in the first column under the new positions, often a later item.
	 */
	private fun keepingFirstVisibleItem(change: () -> Unit) {
		val recyclerView = binding.recyclerViewLayout.recyclerView
		val layoutManager = recyclerView.layoutManager as? LinearLayoutManager
		val firstVisible = layoutManager?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION
		val offset = layoutManager?.findViewByPosition(firstVisible)?.let { layoutManager.getDecoratedTop(it) - recyclerView.paddingTop } ?: 0
		val atTop = !recyclerView.canScrollVertically(-1)
		val before = cloudNodesAdapter.all.toList()
		change()
		val keep = FirstVisibleItem.positionToKeep(before, cloudNodesAdapter.all, firstVisible, atTop)
		if (layoutManager != null && keep != FirstVisibleItem.NONE) {
			// applied in the layout pass of the change itself, after the animations' pre-layout
			layoutManager.scrollToPositionWithOffset(keep, if (atTop) 0 else offset)
		}
	}

	private fun updateEmptyFolderHint() {
		binding.rlViewEmptyFolder.emptyFolderHint.visibility = if (cloudNodesAdapter.isEmpty) VISIBLE else GONE
	}

	private fun fileCanBeChosen(cloudFile: CloudFileModel): Boolean {
		val settings = chooseCloudNodeSettings
		return settings != null && settings.selectionMode().allowsFiles() && settings.namePattern().matcher(cloudFile.name).matches()
	}

	private fun hasCloudNodeSettings(): Boolean = chooseCloudNodeSettings != null

	private fun isSelectionMode(selectionMode: ChooseCloudNodeSettings.SelectionMode):
			Boolean = chooseCloudNodeSettings?.selectionMode() == selectionMode

	fun renderedCloudNodes(): List<CloudNodeModel<*>> = cloudNodesAdapter.renderedCloudNodes()

	fun rootView(): View = binding.slidingCoordinatorLayout

	fun navigationModeChanged(navigationMode: ChooseCloudNodeSettings.NavigationMode) {
		updateNavigationMode(navigationMode)

		if (navigationMode == SELECT_ITEMS) {
			setupViewForNodeSelectionMode()
		} else if (navigationMode == BROWSE_FILES) {
			setupViewForBrowseFilesMode()
		}
	}

	private fun updateNavigationMode(navigationMode: ChooseCloudNodeSettings.NavigationMode) {
		this.navigationMode = navigationMode
		cloudNodesAdapter.updateNavigationMode(navigationMode)
	}

	fun setFilterText(query: String) {
		filterText = query
	}

	fun setSort(comparator: Comparator<CloudNodeModel<*>>) {
		cloudNodesAdapter.setSort(comparator)
	}

	companion object {

		private const val ARG_FOLDER = "folder"
		private const val ARG_CHOOSE_CLOUD_NODE_SETTINGS = "chooseCloudNodeSettings"

		fun newInstance(folder: CloudFolderModel, chooseCloudNodeSettings: ChooseCloudNodeSettings?): BrowseFilesFragment {
			val result = BrowseFilesFragment()
			val args = Bundle()
			args.putSerializable(ARG_FOLDER, folder)
			args.putSerializable(ARG_CHOOSE_CLOUD_NODE_SETTINGS, chooseCloudNodeSettings)
			result.arguments = args
			return result
		}
	}

}
