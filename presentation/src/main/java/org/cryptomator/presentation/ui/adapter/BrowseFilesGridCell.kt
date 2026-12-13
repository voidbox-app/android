package org.cryptomator.presentation.ui.adapter

import android.graphics.Bitmap
import android.view.View.GONE
import android.view.View.VISIBLE
import org.cryptomator.presentation.databinding.ItemBrowseFilesGridBinding
import org.cryptomator.presentation.model.CloudFileModel
import org.cryptomator.presentation.model.CloudFolderModel
import org.cryptomator.presentation.model.CloudNodeModel
import org.cryptomator.presentation.model.ProgressModel
import org.cryptomator.presentation.model.ProgressStateModel.Companion.COMPLETED
import org.cryptomator.presentation.util.FileIcon
import org.cryptomator.presentation.util.ResourceHelper.Companion.getDrawable
import org.cryptomator.presentation.util.ThumbnailSize

/**
 * One cell of the file browser's grid: what a list row shows and does, laid out as a tile with a caption. The grid
 * is only used by the browser itself, never by a chooser, so it knows the browse and the selection modes only.
 */
class BrowseFilesGridCell(private val binding: ItemBrowseFilesGridBinding, private val host: Host) {

	interface Host {

		val listener: BrowseFilesAdapter.ItemClickListener

		/** Selection mode: checkboxes instead of "⋮". */
		val selecting: Boolean

		fun selectedCount(): Int

		fun peekThumbnail(file: CloudFileModel, size: ThumbnailSize): Bitmap?

		fun isOffline(file: CloudFileModel): Boolean

		/** The details line of the file's list row (size • date). */
		fun detailsOf(file: CloudFileModel): String

		fun iconFor(node: CloudNodeModel<*>): Int
	}

	private val itemView = binding.root

	private var bound: CloudNodeModel<*>? = null

	private var shownThumbnail: ThumbnailSize? = null

	private var currentProgressIcon = 0

	fun bind(node: CloudNodeModel<*>) {
		bound = node
		showDetails()
		bindImage(node)
		bindName(node)
		bindActions(node)
		node.progress?.let { showProgress(it) }
	}

	private fun showDetails() {
		itemView.isEnabled = true
		showSelected(false)
		binding.wash.visibility = GONE
		binding.progressChip.visibility = GONE
		binding.controls.visibility = VISIBLE
		binding.settings.visibility = VISIBLE
		binding.itemCheckBox.visibility = GONE
	}

	private fun bindImage(node: CloudNodeModel<*>) {
		if (node is CloudFileModel && (node.icon == FileIcon.IMAGE || node.icon == FileIcon.MOVIE)) {
			val stored = WANTED.lookupOrder().firstNotNullOfOrNull { size -> host.peekThumbnail(node, size)?.let { size to it } }
			showIcon(node)
			stored?.let { (size, thumbnail) -> showThumbnail(thumbnail, size) }
			if (stored?.first != WANTED) {
				host.listener.onThumbnailRequested(node, WANTED)
			}
			return
		}
		showIcon(node)
	}

	private fun showIcon(node: CloudNodeModel<*>) {
		shownThumbnail = null
		binding.tileThumbnail.setImageDrawable(null)
		binding.tileIcon.setImageResource(host.iconFor(node))
		binding.tileIcon.visibility = VISIBLE
		binding.videoBadge.visibility = GONE
	}

	/** A thumbnail of the bound file; a list-sized one only stands in until the grid-sized one arrives. */
	fun showThumbnail(thumbnail: Bitmap, size: ThumbnailSize) {
		if (!WANTED.accepts(size, shownThumbnail)) {
			return
		}
		shownThumbnail = size
		binding.tileThumbnail.setImageBitmap(thumbnail)
		binding.tileIcon.visibility = GONE
		binding.videoBadge.visibility = if ((bound as? CloudFileModel)?.icon == FileIcon.MOVIE) VISIBLE else GONE
	}

	private fun bindName(node: CloudNodeModel<*>) {
		binding.name.wholeText = node.name
		binding.offlineBadge.visibility = if (node is CloudFileModel && host.isOffline(node)) VISIBLE else GONE
		describe(withDetails = true)
	}

	/**
	 * What a screen reader says for the caption, in the order of a list row: the name, "kept offline", and for a file
	 * its details line, which the row replaces with the progress while there is one (the chip is read then).
	 */
	private fun describe(withDetails: Boolean) {
		val node = bound ?: return
		val offline = if (binding.offlineBadge.visibility == VISIBLE) binding.offlineBadge.contentDescription else null
		val details = if (withDetails && node is CloudFileModel) host.detailsOf(node) else null
		binding.name.contentDescription = listOfNotNull(node.name, offline, details).filter { it.isNotEmpty() }.joinToString(", ")
	}

	private fun bindActions(node: CloudNodeModel<*>) {
		binding.settings.setOnClickListener { host.listener.onNodeSettingsClicked(node) }
		itemView.setOnLongClickListener {
			node.isSelected = true
			host.listener.onNodeLongClicked()
			true
		}
		itemView.setOnClickListener {
			when (node) {
				is CloudFileModel -> host.listener.onFileClicked(node)
				is CloudFolderModel -> host.listener.onFolderClicked(node)
			}
		}
		if (host.selecting) {
			bindSelection(node)
		}
	}

	// as in the list: the checkbox carries the state, a tap anywhere on the cell toggles it
	private fun bindSelection(node: CloudNodeModel<*>) {
		binding.settings.visibility = GONE
		binding.itemCheckBox.visibility = VISIBLE
		itemView.setOnLongClickListener(null)
		binding.itemCheckBox.setOnCheckedChangeListener { _, isChecked ->
			node.isSelected = isChecked
			showSelected(isChecked)
			host.listener.onSelectedNodesChanged(host.selectedCount())
		}
		itemView.setOnClickListener { binding.itemCheckBox.toggle() }
		binding.itemCheckBox.isChecked = node.isSelected
		showSelected(node.isSelected)
	}

	fun selectNode(checked: Boolean) {
		binding.itemCheckBox.isChecked = checked
		showSelected(checked)
	}

	private fun showSelected(selected: Boolean) {
		itemView.isActivated = selected
		val scale = if (selected) SELECTED_TILE_SCALE else 1f
		binding.tileContent.scaleX = scale
		binding.tileContent.scaleY = scale
	}

	fun showProgress(progress: ProgressModel?) {
		bound?.progress = progress
		when {
			progress == null -> return
			progress.state() === COMPLETED -> hideProgress()
			// folders show no percentage, only the state
			progress.progress() == ProgressModel.UNKNOWN_PROGRESS_PERCENTAGE || bound is CloudFolderModel -> showProgressState(progress)
			else -> showProgressPercentage(progress)
		}
	}

	private fun showProgressState(progress: ProgressModel) {
		binding.progressChip.visibility = VISIBLE
		showProgressIcon(progress)
		binding.progressBar.visibility = GONE
		binding.progressText.visibility = VISIBLE
		val text = progress.state().textResourceId()
		if (text != 0) binding.progressText.setText(text) else binding.progressText.text = null
		describe(withDetails = false)
		if (progress.progress() == ProgressModel.UNKNOWN_PROGRESS_PERCENTAGE && !progress.state().isSelectable) {
			// locking states, such as moving and deleting
			disableNodeActions()
			binding.wash.visibility = VISIBLE
		}
	}

	private fun showProgressPercentage(progress: ProgressModel) {
		disableNodeActions()
		binding.progressChip.visibility = VISIBLE
		showProgressIcon(progress)
		binding.progressText.visibility = GONE
		binding.progressBar.visibility = VISIBLE
		binding.progressBar.progress = progress.progress()
		describe(withDetails = false)
	}

	private fun showProgressIcon(progress: ProgressModel) {
		val icon = progress.state().imageResourceId()
		binding.progressIcon.visibility = if (icon != 0) VISIBLE else GONE
		if (icon != 0 && icon != currentProgressIcon) {
			currentProgressIcon = icon
			binding.progressIcon.setImageDrawable(getDrawable(icon))
		}
	}

	private fun disableNodeActions() {
		itemView.isEnabled = false
		binding.controls.visibility = GONE
	}

	fun hideProgress() {
		bound?.progress = null
		bound?.let { node ->
			itemView.isEnabled = true
			binding.wash.visibility = GONE
			binding.progressChip.visibility = GONE
			describe(withDetails = true)
			binding.controls.visibility = VISIBLE
			binding.settings.visibility = if (host.selecting) GONE else VISIBLE
			binding.itemCheckBox.visibility = if (host.selecting) VISIBLE else GONE
			if (host.selecting) {
				showSelected(node.isSelected)
			}
		}
	}

	private companion object {

		val WANTED = ThumbnailSize.GRID

		const val SELECTED_TILE_SCALE = 0.86f
	}
}
