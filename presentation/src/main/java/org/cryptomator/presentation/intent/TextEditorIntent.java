package org.cryptomator.presentation.intent;

import org.cryptomator.generator.Intent;
import org.cryptomator.presentation.editor.TextEditorActivity;

@Intent(TextEditorActivity.class)
public interface TextEditorIntent {

	String textFileKey();

}
