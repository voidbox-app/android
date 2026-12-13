package org.cryptomator.presentation.util

/**
 * Where a folder inside a vault is, in the words the file browser and the folder chooser show:
 * the title, the path above it and the parent to go up to.
 * Paths are vault-relative ("" or "/" is the vault root).
 */
object FolderLocation {

	const val SEPARATOR = " › "

	private fun segments(path: String): List<String> = path.trim('/').split('/').filter { it.isNotEmpty() }

	/** The current folder's name; the vault name at the vault root. */
	fun title(path: String, vaultName: String): String = segments(path).lastOrNull() ?: vaultName

	/** E.g. "Vault › Photos" for "/Photos/2026"; null at the vault root. */
	fun pathAbove(path: String, vaultName: String): String? = partsAbove(path, vaultName).takeIf { it.isNotEmpty() }?.joinToString(SEPARATOR)

	/** E.g. ["Vault", "Photos"] for "/Photos/2026"; empty at the vault root. */
	fun partsAbove(path: String, vaultName: String): List<String> {
		val segments = segments(path)
		if (segments.isEmpty()) {
			return emptyList()
		}
		return listOf(vaultName) + segments.dropLast(1)
	}

	/** The folder Up opens: the vault name one level below the root; null at the vault root. */
	fun parentName(path: String, vaultName: String): String? {
		val segments = segments(path)
		return when (segments.size) {
			0 -> null
			1 -> vaultName
			else -> segments[segments.size - 2]
		}
	}

	/** How system Back and Up reach the parent folder. */
	enum class ParentStep {
		/** the previous folder is on the fragment back stack */
		POP_BACK_STACK,

		/** the move chooser opened in a nested folder: its parent is opened anew */
		OPEN_PARENT,

		/** no parent to go to: Back falls through to the default (closes the screen), Up is disabled */
		NONE
	}

	/**
	 * The one rule for system Back and Up. [hasParent] is asked only when the back stack is empty in the move chooser.
	 */
	fun parentStep(backStackEntries: Int, isMoveChooser: Boolean, hasParent: () -> Boolean): ParentStep = when {
		backStackEntries > 0 -> ParentStep.POP_BACK_STACK
		isMoveChooser && hasParent() -> ParentStep.OPEN_PARENT
		else -> ParentStep.NONE
	}
}
