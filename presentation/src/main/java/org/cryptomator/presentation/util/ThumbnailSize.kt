package org.cryptomator.presentation.util

/** The two thumbnail sets: rows of the list show the small one, cells of the grid the large one. */
enum class ThumbnailSize(val px: Int) {

	/** 192 px on the short side, for the 40dp slot of a list row. */
	LIST(192),

	/** 384 px on the short side, for a grid cell of about 121dp. */
	GRID(384);

	/** Sizes worth showing for this one, best first: the grid shows the list's thumbnail until its own exists. */
	fun lookupOrder(): List<ThumbnailSize> = when (this) {
		GRID -> listOf(GRID, LIST)
		LIST -> listOf(LIST)
	}

	/** Whether a view that wants this size should show an [incoming] thumbnail while it shows [shown] (null: the type icon). */
	fun accepts(incoming: ThumbnailSize, shown: ThumbnailSize?): Boolean {
		return incoming == this || (shown == null && incoming in lookupOrder())
	}

	/**
	 * What the stored name of a thumbnail is hashed from. The list set keeps the input it always had, so thumbnails
	 * stored before the grid existed stay valid; the grid set adds its size, so the two sets never share a name.
	 */
	fun nameInput(path: String, modified: Long?, size: Long?): String {
		val legacy = "$path|$modified|$size"
		return if (this == LIST) legacy else "$legacy|$px"
	}
}
