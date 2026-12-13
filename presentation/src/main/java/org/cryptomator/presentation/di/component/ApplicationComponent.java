package org.cryptomator.presentation.di.component;

import android.content.Context;

import org.cryptomator.data.cloud.crypto.CryptorsModule;
import org.cryptomator.data.db.DatabaseModule;
import org.cryptomator.data.repository.DispatchingCloudContentRepository;
import org.cryptomator.data.repository.RepositoryModule;
import org.cryptomator.data.util.NetworkConnectionCheck;
import org.cryptomator.domain.executor.PostExecutionThread;
import org.cryptomator.domain.executor.ThreadExecutor;
import org.cryptomator.domain.repository.CloudContentRepository;
import org.cryptomator.domain.repository.CloudRepository;
import org.cryptomator.domain.repository.SharepointRepository;
import org.cryptomator.domain.repository.UpdateCheckRepository;
import org.cryptomator.domain.repository.VaultRepository;
import org.cryptomator.presentation.di.module.ApplicationModule;
import org.cryptomator.presentation.di.module.ThreadModule;
import org.cryptomator.presentation.service.ProductPricesCache;
import org.cryptomator.presentation.util.ContentResolverUtil;
import org.cryptomator.presentation.util.FileUtil;
import org.cryptomator.presentation.util.FolderListingCache;
import org.cryptomator.presentation.util.ImagePreviewLists;
import org.cryptomator.presentation.util.ThumbnailCache;
import org.cryptomator.presentation.util.VaultMedia;
import org.cryptomator.presentation.util.OfflineFiles;

import javax.inject.Singleton;

import dagger.Component;

@Singleton
@Component(modules = {ApplicationModule.class, ThreadModule.class, DatabaseModule.class, RepositoryModule.class, CryptorsModule.class})
public interface ApplicationComponent {

	Context context();

	ThreadExecutor threadExecutor();

	PostExecutionThread postExecutionThread();

	VaultRepository vaultRepository();

	CloudContentRepository cloudContentRepository();

	DispatchingCloudContentRepository dispatchingCloudContentRepository();

	CloudRepository cloudRepository();

	SharepointRepository sharepointRepository();

	UpdateCheckRepository updateCheckRepository();

	FileUtil fileUtil();

	ThumbnailCache thumbnailCache();

	VaultMedia vaultMedia();

	OfflineFiles offlineFiles();

	FolderListingCache folderListingCache();

	ImagePreviewLists imagePreviewLists();

	ContentResolverUtil contentResolverUtil();

	NetworkConnectionCheck networkConnectionCheck();

	ProductPricesCache productPricesCache();

}
