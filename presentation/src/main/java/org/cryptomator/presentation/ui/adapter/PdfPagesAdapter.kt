package org.cryptomator.presentation.ui.adapter

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import org.cryptomator.presentation.databinding.ItemPdfPageBinding
import org.cryptomator.presentation.ui.imagepreview.PdfPageScalesCalculator
import org.cryptomator.presentation.util.PdfPages

/**
 * One zoomable page per item; pages render lazily and stay in the PdfPages cache. The page bitmaps belong to that
 * cache: a view only drops its drawable and never recycles a bitmap. Dropping the drawable also resets the zoom, so
 * a rebound item starts at fit.
 */
class PdfPagesAdapter(private val pages: PdfPages) : RecyclerView.Adapter<PdfPagesAdapter.PageHolder>() {

	override fun getItemCount(): Int = pages.pageCount

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
		val binding = ItemPdfPageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
		binding.pageView.zoomable.setScalesCalculator(PdfPageScalesCalculator)
		return PageHolder(binding)
	}

	override fun onBindViewHolder(holder: PageHolder, position: Int) {
		holder.bind(position)
	}

	override fun onViewRecycled(holder: PageHolder) {
		holder.binding.pageView.setImageDrawable(null)
	}

	inner class PageHolder(val binding: ItemPdfPageBinding) : RecyclerView.ViewHolder(binding.root) {

		fun bind(position: Int) {
			binding.pageView.setImageDrawable(null)
			binding.progress.visibility = View.VISIBLE
			val width = binding.root.resources.displayMetrics.widthPixels * 2
			pages.render(position, width) { bitmap ->
				if (bindingAdapterPosition == position) {
					binding.pageView.setImageDrawable(pageDrawable(bitmap))
					binding.progress.visibility = View.GONE
				}
			}
		}

		/**
		 * One bitmap pixel is one content pixel for ZoomImage, whatever density the bitmap carries, so the zoom steps
		 * of PdfPageZoom count in rendered pixels. The density is set on the drawable, not on the shared bitmap.
		 */
		private fun pageDrawable(bitmap: Bitmap): BitmapDrawable = BitmapDrawable(binding.root.resources, bitmap).apply {
			setTargetDensity(bitmap.density)
		}
	}
}
