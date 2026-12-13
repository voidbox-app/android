package org.cryptomator.presentation.ui.adapter

import android.content.Context
import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.cryptomator.presentation.R
import kotlin.math.roundToInt

/** Puts the file browser's recycler view into list or grid layout. */
object BrowseFilesLayout {

	/**
	 * Lays [recyclerView], inside [swipeRefreshLayout], out as a list or a grid of [adapter]'s nodes. With
	 * [keepFirstVisible] the item at the top stays at the top, as when the user switches between list and grid.
	 */
	fun apply(recyclerView: RecyclerView, swipeRefreshLayout: SwipeRefreshLayout, adapter: BrowseFilesAdapter, grid: Boolean, keepFirstVisible: Boolean = false) {
		val before = if (keepFirstVisible) recyclerView.layoutManager as? LinearLayoutManager else null
		keepingFirstVisible(before) {
			val resources = recyclerView.resources
			val bottom = resources.getDimensionPixelSize(R.dimen.browse_files_bottom_padding)
			for (index in recyclerView.itemDecorationCount - 1 downTo 0) {
				if (recyclerView.getItemDecorationAt(index) is GridSpacing) {
					recyclerView.removeItemDecorationAt(index)
				}
			}
			adapter.showsGrid = grid
			// the grid's space above the first row is kept out of the scrolling content: a top padding there would have
			// RecyclerView lay out a row ending exactly at its edge, which its grid then moves on the next layout pass.
			// It goes on the swipe refresh layout, which lays the list out inside its padding (and ignores margins); not
			// clipping to it keeps the refresh circle sliding in from the very top.
			val top = if (grid) resources.getDimensionPixelSize(R.dimen.browse_files_grid_top_padding) else 0
			swipeRefreshLayout.clipToPadding = false
			swipeRefreshLayout.setPadding(swipeRefreshLayout.paddingLeft, top, swipeRefreshLayout.paddingRight, swipeRefreshLayout.paddingBottom)
			val layoutManager = if (grid) {
				val dimensions = Dimensions(recyclerView.context)
				recyclerView.addItemDecoration(GridSpacing(dimensions))
				// the sides depend on the width, set by ColumnsByWidth on its first layout pass
				recyclerView.setPadding(recyclerView.paddingLeft, 0, recyclerView.paddingRight, bottom)
				ColumnsByWidth(recyclerView, dimensions)
			} else {
				recyclerView.setPadding(0, 0, 0, bottom)
				LinearLayoutManager(recyclerView.context)
			}
			recyclerView.layoutManager = layoutManager
			layoutManager
		}
	}

	/**
	 * The one way the first visible item is kept, for the list/grid switch and for a new column count alike: remembers
	 * it in [before] (none: nothing to keep), lets [relayout] change the layout and return the layout manager now in
	 * charge, and has that one start its next layout pass with the item's row at the top.
	 */
	private fun keepingFirstVisible(before: LinearLayoutManager?, relayout: () -> LinearLayoutManager) {
		val firstVisible = before?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION
		val after = relayout()
		if (firstVisible != RecyclerView.NO_POSITION) {
			// a grid moves the position to the start of its row itself
			after.scrollToPositionWithOffset(firstVisible, 0)
		}
	}

	private class Dimensions(val context: Context) {

		private val resources = context.resources
		private val margin = resources.getDimensionPixelSize(R.dimen.browse_files_grid_margin)
		private val wideMargin = resources.getDimensionPixelSize(R.dimen.browse_files_grid_margin_wide)
		private val wideFrom = resources.getDimension(R.dimen.browse_files_grid_wide_from)
		private val columnGap = resources.getDimensionPixelSize(R.dimen.browse_files_grid_column_gap)
		val rowGap = resources.getDimensionPixelSize(R.dimen.browse_files_grid_row_gap)
		private val minCell = resources.getDimension(R.dimen.browse_files_grid_min_cell)

		private fun marginFor(width: Int) = BrowseFilesGridGeometry.margin(width.toFloat(), margin.toFloat(), wideMargin.toFloat(), wideFrom).roundToInt()

		fun columnsFor(width: Int) = BrowseFilesGridGeometry.columns(width.toFloat(), marginFor(width).toFloat(), columnGap.toFloat(), minCell)

		fun spacingFor(width: Int) = BrowseFilesGridGeometry.spacing(marginFor(width), columnGap)
	}

	/**
	 * As many columns as the width holds; counted again when the width changes, e.g. on rotation, keeping the first
	 * visible item in the first row. Made for [recyclerView] and set only on it, so the reference lives exactly as long
	 * as the layout manager is in use there.
	 */
	private class ColumnsByWidth(private val recyclerView: RecyclerView, private val dimensions: Dimensions) : GridLayoutManager(dimensions.context, 1) {

		private var laidOutWidth = 0

		override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
			if (width > 0 && width != laidOutWidth) {
				// on the first pass there is nothing to keep; later, RecyclerView would start from a later item
				keepingFirstVisible(if (laidOutWidth != 0) this else null) {
					laidOutWidth = width
					// the margin is wider from 820dp on; the new padding counts in this pass already
					val spacing = dimensions.spacingFor(width)
					recyclerView.setPadding(spacing.paddingLeft, recyclerView.paddingTop, spacing.paddingRight, recyclerView.paddingBottom)
					spanCount = dimensions.columnsFor(width)
					this
				}
			}
			super.onLayoutChildren(recycler, state)
		}
	}

	/**
	 * The design's margins and gaps: every cell gets the same offsets, the list's padding the rest of the margin, see
	 * [BrowseFilesGridGeometry.spacing]. With an odd gap the cells get one pixel more on the right, and the right
	 * padding one less, so both edges keep the margin and every gap is whole. Right-to-left layouts still come out
	 * right: the offsets are the same for every cell, whichever end the first column is at.
	 */
	private class GridSpacing(private val dimensions: Dimensions) : RecyclerView.ItemDecoration() {

		override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
			val spacing = dimensions.spacingFor(parent.width)
			outRect.set(spacing.cellLeft, 0, spacing.cellRight, dimensions.rowGap)
		}
	}
}
