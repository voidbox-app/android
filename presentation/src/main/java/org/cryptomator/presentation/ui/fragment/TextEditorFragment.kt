package org.cryptomator.presentation.ui.fragment

import android.os.Bundle
import android.text.InputFilter
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.View
import androidx.annotation.NonNull
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import org.cryptomator.generator.Fragment
import org.cryptomator.presentation.R
import org.cryptomator.presentation.databinding.FragmentTextEditorBinding
import org.cryptomator.presentation.ui.layout.applySystemBarsMargins
import org.cryptomator.presentation.ui.layout.applySystemBarsPadding
import org.cryptomator.presentation.ui.layout.attachFastScrollThumb
import org.cryptomator.presentation.viewmodel.FieldContent
import org.cryptomator.presentation.viewmodel.TextEditorViewModel

@Fragment
class TextEditorFragment : BaseFragment<FragmentTextEditorBinding>(FragmentTextEditorBinding::inflate) {

	private val viewModel: TextEditorViewModel by activityViewModels()

	// disabling the field instead would take its focus and the keyboard
	private val rejectEdits = InputFilter { _, _, _, text, start, end -> text.subSequence(start, end) }
	private var fastScrollCleanup: (() -> Unit)? = null
	private var caretAutoScrollWatcher: TextWatcher? = null

	val textFileContent: String
		get() = binding.textEditor.text.toString()

	override fun setupView() {
		// no-op
	}

	private fun takeFieldContent(content: FieldContent) {
		binding.textEditor.filters = emptyArray()
		when (content) {
			is FieldContent.FileText -> binding.textEditor.setText(content.text)
			is FieldContent.Snapshot -> binding.textEditor.onRestoreInstanceState(content.state)
		}
		viewModel.fieldContentTaken()
	}

	fun keepField() {
		if (view != null) {
			binding.textEditor.onSaveInstanceState()?.let { viewModel.keepField(it) }
		}
	}

	/** On an editable field setText also forgets the undo history, which holds the text of each edit. */
	fun clearAfterLock() {
		if (view == null) {
			return
		}
		hideKeyboard(binding.textEditor)
		binding.textEditor.setText("")
	}

	fun onQueryText(query: String) {
		clearSpans(binding.textEditor)

		if (query.isEmpty()) {
			viewModel.keepSearch(query, viewModel.state.value.search.position)
			return
		}

		viewModel.keepSearch(query, -1)

		onNextQuery()
	}

	fun onPreviousQuery() {
		onQuery(Direction.PREVIOUS)
	}

	fun onNextQuery() {
		onQuery(Direction.NEXT)
	}

	private fun onQuery(direction: Direction) {
		val search = viewModel.state.value.search
		val query = search.query ?: return

		clearSpans(binding.textEditor)

		val fulltext = binding.textEditor.text.toString().lowercase()
		val lowercaseQuery = query.lowercase()
		val start = when (direction) {
			Direction.PREVIOUS -> search.position - 1
			Direction.NEXT -> search.position + 1
		}
		val index = when (direction) {
			Direction.PREVIOUS -> fulltext.lastIndexOf(lowercaseQuery, start)
			Direction.NEXT -> fulltext.indexOf(lowercaseQuery, start)
		}

		if (index < 0) {
			viewModel.keepSearch(query, start)
			return
		}

		viewModel.keepSearch(query, index)
		binding.textEditor.text?.setSpan(
			BackgroundColorSpan(ContextCompat.getColor(context(), R.color.colorPrimaryTransparent)),
			index,
			index + lowercaseQuery.length,
			Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
		)
		binding.textEditor.setSelection(index, index + lowercaseQuery.length)
		binding.textEditor.post { scrollCaretIntoView() }
	}

	private fun clearSpans(@NonNull editable: TextInputEditText) {
		editable.text
			?.getSpans(0, editable.length(), BackgroundColorSpan::class.java)
			?.forEach { span ->
				editable.text?.removeSpan(span)
			}
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		binding.textViewWrapper.applySystemBarsPadding(left = true, right = true, bottom = true)
		binding.scrollThumb.applySystemBarsMargins(end = true, bottom = true)
		binding.scrollTrack.applySystemBarsMargins(end = true, bottom = true)
		fastScrollCleanup = binding.textViewWrapper.attachFastScrollThumb(binding.scrollThumb, binding.scrollTrack, binding.textEditor)
		binding.textEditor.filters = arrayOf(rejectEdits)
		// before the caret is followed, which would scroll away from the restored position
		viewModel.state.value.pendingFieldContent?.let { takeFieldContent(it) }
		setupCaretAutoScroll()
		viewLifecycleOwner.lifecycleScope.launch {
			viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
				viewModel.state.mapNotNull { it.pendingFieldContent }.collect { takeFieldContent(it) }
			}
		}
	}

	override fun onDestroyView() {
		fastScrollCleanup?.invoke()
		fastScrollCleanup = null
		caretAutoScrollWatcher?.let { binding.textEditor.removeTextChangedListener(it) }
		caretAutoScrollWatcher = null
		super.onDestroyView()
	}

	private fun setupCaretAutoScroll() {
		caretAutoScrollWatcher = binding.textEditor.doAfterTextChanged {
			binding.textEditor.post { scrollCaretIntoView() }
		}
	}

	private fun scrollCaretIntoView() {
		val editor = binding.textEditor
		val scroll = binding.textViewWrapper
		val layout = editor.layout ?: return
		val line = layout.getLineForOffset(editor.selectionEnd)
		val lineTop = editor.paddingTop + layout.getLineTop(line)
		val lineBottom = editor.paddingTop + layout.getLineBottom(line)
		val visibleHeight = scroll.height - scroll.paddingTop - scroll.paddingBottom
		when {
			lineTop < scroll.scrollY -> scroll.smoothScrollTo(0, lineTop)
			lineBottom > scroll.scrollY + visibleHeight -> scroll.smoothScrollTo(0, lineBottom - visibleHeight)
		}
	}

	enum class Direction { PREVIOUS, NEXT }
}
