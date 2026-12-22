package org.cryptomator.presentation.intent;

import org.cryptomator.generator.Intent;
import org.cryptomator.presentation.editor.TextEditorActivity;
import org.cryptomator.presentation.model.CloudFileModel;

@Intent(TextEditorActivity.class)
public interface TextEditorIntent {

	CloudFileModel textFile();

}
