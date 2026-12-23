package org.cryptomator.presentation.intent;

import org.cryptomator.generator.Intent;
import org.cryptomator.presentation.viewer.image.ImagePreviewActivity;

@Intent(ImagePreviewActivity.class)
public interface ImagePreviewIntent {

	/** The key of the image list in ImagePreviewLists; the list itself stays in memory. */
	String imageListKey();

}
