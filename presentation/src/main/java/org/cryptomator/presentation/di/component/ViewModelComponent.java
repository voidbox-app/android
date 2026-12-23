package org.cryptomator.presentation.di.component;

import org.cryptomator.domain.di.PerView;
import org.cryptomator.presentation.connection.webdav.WebDavAddOrChangeViewModel;
import org.cryptomator.presentation.editor.TextEditorViewModel;
import org.cryptomator.presentation.settings.SettingsViewModel;
import org.cryptomator.presentation.viewer.image.ImagePreviewViewModel;

import dagger.Component;

/**
 * Built once per ViewModel, which outlives its Activity: nothing in this graph may need an Activity.
 */
@PerView
@Component(dependencies = ApplicationComponent.class)
public interface ViewModelComponent {

	TextEditorViewModel.Factory textEditorViewModelFactory();

	WebDavAddOrChangeViewModel.Factory webDavAddOrChangeViewModelFactory();

	ImagePreviewViewModel.Factory imagePreviewViewModelFactory();

	SettingsViewModel.Factory settingsViewModelFactory();

}
