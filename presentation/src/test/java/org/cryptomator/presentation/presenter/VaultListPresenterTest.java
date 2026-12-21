package org.cryptomator.presentation.presenter;

import android.app.Activity;

import com.google.common.base.Optional;

import org.cryptomator.data.cloud.crypto.CryptoCloud;
import org.cryptomator.data.util.NetworkConnectionCheck;
import org.cryptomator.domain.Cloud;
import org.cryptomator.domain.CloudFolder;
import org.cryptomator.domain.CloudType;
import org.cryptomator.domain.OnedriveCloud;
import org.cryptomator.domain.UnverifiedVaultConfig;
import org.cryptomator.domain.Vault;
import org.cryptomator.domain.usecases.GetDecryptedCloudForVaultUseCase;
import org.cryptomator.domain.usecases.ResultHandler;
import org.cryptomator.domain.usecases.cloud.GetRootFolderUseCase;
import org.cryptomator.domain.usecases.vault.DeleteVaultUseCase;
import org.cryptomator.domain.usecases.vault.GetUnverifiedVaultConfigUseCase;
import org.cryptomator.domain.usecases.vault.GetVaultListUseCase;
import org.cryptomator.domain.usecases.vault.ListCBCEncryptedPasswordVaultsUseCase;
import org.cryptomator.domain.usecases.vault.LockVaultUseCase;
import org.cryptomator.domain.usecases.vault.MoveVaultPositionUseCase;
import org.cryptomator.domain.usecases.vault.RemoveStoredVaultPasswordsUseCase;
import org.cryptomator.domain.usecases.vault.RenameVaultUseCase;
import org.cryptomator.domain.usecases.vault.SaveVaultUseCase;
import org.cryptomator.domain.usecases.vault.SaveVaultsUseCase;
import org.cryptomator.domain.usecases.vault.UnlockToken;
import org.cryptomator.domain.usecases.vault.UpdateVaultParameterIfChangedRemotelyUseCase;
import org.cryptomator.presentation.exception.ExceptionHandlers;
import org.cryptomator.presentation.model.CloudFolderModel;
import org.cryptomator.presentation.model.VaultModel;
import org.cryptomator.presentation.model.mappers.CloudFolderModelMapper;
import org.cryptomator.presentation.ui.activity.view.VaultListView;
import org.cryptomator.presentation.util.OfflineFiles;
import org.cryptomator.presentation.util.ThumbnailCache;
import org.cryptomator.presentation.workflow.AddExistingVaultWorkflow;
import org.cryptomator.presentation.workflow.AuthenticationExceptionHandler;
import org.cryptomator.presentation.workflow.CreateNewVaultWorkflow;
import org.cryptomator.util.SharedPreferencesHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.List;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static java.util.Arrays.asList;

public class VaultListPresenterTest {

	private static final String A_NEW_VAULT_NAME = "Haribo";

	private static final Cloud A_CLOUD = OnedriveCloud //
			.aOnedriveCloud() //
			.build();

	private static final Vault AN_UNLOCKED_VAULT = Vault.aVault() //
			.withId(1L) //
			.withPosition(1) //
			.withName("Top Secret") //
			.withPath("/top secret") //
			.withCloudType(CloudType.DROPBOX) //
			.withUnlocked(true).build();

	private static final Vault ANOTHER_VAULT_WITH_CLOUD = Vault.aVault() //
			.withId(2L) //
			.withPosition(2) //
			.withName("Trip to the moon") //
			.withPath("/trip to the moon") //
			.withCloudType(CloudType.ONEDRIVE) //
			.withCloud(A_CLOUD).build();

	private static final Vault A_VAULT_WITH_NEW_NAME = Vault.aVault() //
			.withId(3L) //
			.withPosition(3) //
			.withName(A_NEW_VAULT_NAME) //
			.withPath("/trip to the moon") //
			.withCloudType(CloudType.GOOGLE_DRIVE) //
			.withUnlocked(false) //
			.build();

	private static final Vault AN_UNLOCKED_VAULT_WITH_CLOUD = Vault.aCopyOf(AN_UNLOCKED_VAULT) //
			.withCloud(A_CLOUD) //
			.build();

	private static final VaultModel AN_UNLOCKED_VAULT_MODEL = new VaultModel(AN_UNLOCKED_VAULT);

	private static final VaultModel AN_UNLOCKED_VAULT_MODEL_WITH_CLOUD = new VaultModel(AN_UNLOCKED_VAULT_WITH_CLOUD);

	private static final VaultModel ANOTHER_VAULT_MODEL_WITH_CLOUD = new VaultModel(ANOTHER_VAULT_WITH_CLOUD);

	private static final VaultModel A_VAULT_MODEL_WITH_NEW_NAME = new VaultModel(A_VAULT_WITH_NEW_NAME);

	private static final Throwable AN_EXCEPTION = new Exception();
	private final CloudFolderModelMapper cloudNodeModelMapper = Mockito.mock(CloudFolderModelMapper.class);
	public Activity activity = Mockito.mock(Activity.class);
	private VaultListView vaultListView = Mockito.mock(VaultListView.class);
	private GetVaultListUseCase getVaultListUseCase = Mockito.mock(GetVaultListUseCase.class);
	private DeleteVaultUseCase deleteVaultUseCase = Mockito.mock(DeleteVaultUseCase.class);
	private ThumbnailCache thumbnailCache = Mockito.mock(ThumbnailCache.class);
	private DeleteVaultUseCase.Launcher deleteVaultUseCaseLauncher = Mockito.mock(DeleteVaultUseCase.Launcher.class);
	private RenameVaultUseCase renameVaultUseCase = Mockito.mock(RenameVaultUseCase.class);
	private RenameVaultUseCase.Launcher renameVaultUseCaseLauncher = Mockito.mock(RenameVaultUseCase.Launcher.class);
	private LockVaultUseCase lockVaultUseCase = Mockito.mock(LockVaultUseCase.class);
	private LockVaultUseCase.Launcher lockVaultUseCaseLauncher = Mockito.mock(LockVaultUseCase.Launcher.class);
	private GetDecryptedCloudForVaultUseCase getDecryptedCloudForVaultUseCase = Mockito.mock(GetDecryptedCloudForVaultUseCase.class);
	private UnlockToken unlockToken = Mockito.mock(UnlockToken.class);
	private GetRootFolderUseCase getRootFolderUseCase = Mockito.mock(GetRootFolderUseCase.class);
	private AddExistingVaultWorkflow addExistingVaultWorkflow = Mockito.mock(AddExistingVaultWorkflow.class);
	private CreateNewVaultWorkflow createNewVaultWorkflow = Mockito.mock(CreateNewVaultWorkflow.class);
	private SaveVaultUseCase saveVaultUseCase = Mockito.mock(SaveVaultUseCase.class);
	private MoveVaultPositionUseCase moveVaultPositionUseCase = Mockito.mock(MoveVaultPositionUseCase.class);
	private UpdateVaultParameterIfChangedRemotelyUseCase updateVaultParameterIfChangedRemotelyUseCase = Mockito.mock(UpdateVaultParameterIfChangedRemotelyUseCase.class);
	private ListCBCEncryptedPasswordVaultsUseCase listCBCEncryptedPasswordVaultsUseCase = Mockito.mock(ListCBCEncryptedPasswordVaultsUseCase.class);
	private RemoveStoredVaultPasswordsUseCase removeStoredVaultPasswordsUseCase = Mockito.mock(RemoveStoredVaultPasswordsUseCase.class);
	private SaveVaultsUseCase saveVaultsUseCase = Mockito.mock(SaveVaultsUseCase.class);
	private NetworkConnectionCheck networkConnectionCheck = Mockito.mock(NetworkConnectionCheck.class);
	private AuthenticationExceptionHandler authenticationExceptionHandler = Mockito.mock(AuthenticationExceptionHandler.class);
	private SharedPreferencesHandler sharedPreferencesHandler = Mockito.mock(SharedPreferencesHandler.class);
	private GetUnverifiedVaultConfigUseCase getUnverifiedVaultConfigUseCase = Mockito.mock(GetUnverifiedVaultConfigUseCase.class);
	private GetUnverifiedVaultConfigUseCase.Launcher getUnverifiedVaultConfigLauncher = Mockito.mock(GetUnverifiedVaultConfigUseCase.Launcher.class);
	private ExceptionHandlers exceptionMappings = Mockito.mock(ExceptionHandlers.class);
	private VaultListPresenter inTest;

	@BeforeEach
	public void setup() {
		inTest = new VaultListPresenter(getVaultListUseCase, //
				deleteVaultUseCase, //
				thumbnailCache, //
				Mockito.mock(OfflineFiles.class), //
				renameVaultUseCase, //
				lockVaultUseCase, //
				getDecryptedCloudForVaultUseCase, //
				getRootFolderUseCase, //
				addExistingVaultWorkflow, //
				createNewVaultWorkflow, //
				saveVaultUseCase, //
				moveVaultPositionUseCase, //
				updateVaultParameterIfChangedRemotelyUseCase, //
				listCBCEncryptedPasswordVaultsUseCase, //
				removeStoredVaultPasswordsUseCase, //
				saveVaultsUseCase, //
				networkConnectionCheck, //
				authenticationExceptionHandler, //
				cloudNodeModelMapper, //
				sharedPreferencesHandler, //
				new UnlockWait(getUnverifiedVaultConfigUseCase, authenticationExceptionHandler), //
				exceptionMappings);
		when(vaultListView.activity()).thenReturn(activity);
		when(getUnverifiedVaultConfigUseCase.withVault(Mockito.any())).thenReturn(getUnverifiedVaultConfigLauncher);
		inTest.setView(vaultListView);
	}

	@Test
	public void testTapOnALockedVaultShowsTheWaitAndASecondTapIsIgnored() {
		inTest.onVaultClicked(ANOTHER_VAULT_MODEL_WITH_CLOUD);

		verify(vaultListView).showUnlockWait(ANOTHER_VAULT_MODEL_WITH_CLOUD);
		verify(getUnverifiedVaultConfigLauncher).run(Mockito.any());

		inTest.onVaultClicked(ANOTHER_VAULT_MODEL_WITH_CLOUD);

		verify(getUnverifiedVaultConfigLauncher, times(1)).run(Mockito.any());
		verify(getUnverifiedVaultConfigUseCase, never()).unsubscribe();
		verify(vaultListView, never()).showUnlockWait(null);
	}

	@Test
	public void testTapOnAnUnlockedVaultDuringAWaitEndsTheWaitAndOpensItsFiles() {
		GetDecryptedCloudForVaultUseCase.Launcher decryptedCloudLauncher = Mockito.mock(GetDecryptedCloudForVaultUseCase.Launcher.class);
		GetRootFolderUseCase.Launcher rootFolderLauncher = Mockito.mock(GetRootFolderUseCase.Launcher.class);
		CryptoCloud decryptedCloud = Mockito.mock(CryptoCloud.class);
		CloudFolder root = Mockito.mock(CloudFolder.class);
		CloudFolderModel rootModel = Mockito.mock(CloudFolderModel.class);
		when(getDecryptedCloudForVaultUseCase.withVault(AN_UNLOCKED_VAULT_WITH_CLOUD)).thenReturn(decryptedCloudLauncher);
		when(getRootFolderUseCase.withCloud(decryptedCloud)).thenReturn(rootFolderLauncher);
		when(root.getCloud()).thenReturn(decryptedCloud);
		when(decryptedCloud.getVault()).thenReturn(AN_UNLOCKED_VAULT_WITH_CLOUD);
		when(cloudNodeModelMapper.toModel(root)).thenReturn(rootModel);
		inTest.onVaultClicked(ANOTHER_VAULT_MODEL_WITH_CLOUD);
		ArgumentCaptor<ResultHandler<Optional<UnverifiedVaultConfig>>> pendingDownload = ArgumentCaptor.forClass(ResultHandler.class);
		verify(getUnverifiedVaultConfigLauncher).run(pendingDownload.capture());

		inTest.onVaultClicked(AN_UNLOCKED_VAULT_MODEL_WITH_CLOUD);

		verify(getUnverifiedVaultConfigUseCase).unsubscribe();
		verify(vaultListView).showUnlockWait(null);
		ArgumentCaptor<ResultHandler<Cloud>> decryptedCloudHandler = ArgumentCaptor.forClass(ResultHandler.class);
		verify(decryptedCloudLauncher).run(decryptedCloudHandler.capture());
		decryptedCloudHandler.getValue().onSuccess(decryptedCloud);
		ArgumentCaptor<ResultHandler<CloudFolder>> rootFolderHandler = ArgumentCaptor.forClass(ResultHandler.class);
		verify(rootFolderLauncher).run(rootFolderHandler.capture());
		rootFolderHandler.getValue().onSuccess(root);
		verify(vaultListView).navigateToVaultContent(AN_UNLOCKED_VAULT_MODEL_WITH_CLOUD, rootModel);

		// the waiting vault's file arriving late opens no prompt over the files
		pendingDownload.getValue().onSuccess(Optional.absent());
		verify(activity, never()).startActivityForResult(Mockito.any(), Mockito.anyInt());
	}

	@Test
	public void testVaultMenuEndsTheWait() {
		inTest.onVaultClicked(ANOTHER_VAULT_MODEL_WITH_CLOUD);

		inTest.onVaultSettingsClicked(AN_UNLOCKED_VAULT_MODEL);

		verify(getUnverifiedVaultConfigUseCase).unsubscribe();
		verify(vaultListView).showUnlockWait(null);
		verify(vaultListView).showVaultSettingsDialog(AN_UNLOCKED_VAULT_MODEL);
	}

	@Test
	public void testOnWindowsFocusChangedTrue() {
		inTest.onWindowFocusChanged(true);

		verify(vaultListView).hideVaultCreationHint();
		verify(getVaultListUseCase).run(Mockito.any());
	}

	@Test
	public void testOnWindowsFocusChangedFalse() {
		inTest.onWindowFocusChanged(false);

		verify(vaultListView, never()).hideVaultCreationHint();
		verify(getVaultListUseCase, never()).run(Mockito.any());
	}

	@Test
	public void testLoadVaultListWithEmptyVaultList() {
		ArgumentCaptor<ResultHandler<List<Vault>>> captor = ArgumentCaptor.forClass(ResultHandler.class);

		inTest.loadVaultList();
		verify(vaultListView).hideVaultCreationHint();
		verify(getVaultListUseCase).run(captor.capture());

		captor.getValue().onSuccess(Collections.emptyList());

		verify(vaultListView).showVaultCreationHint();
	}

	@Test
	public void testLoadVaultListWithVaultList() {
		ArgumentCaptor<ResultHandler<List<Vault>>> captor = ArgumentCaptor.forClass(ResultHandler.class);

		inTest.loadVaultList();
		verify(vaultListView).hideVaultCreationHint();
		verify(getVaultListUseCase).run(captor.capture());

		captor.getValue().onSuccess(asList(AN_UNLOCKED_VAULT, ANOTHER_VAULT_WITH_CLOUD));

		verify(vaultListView, times(2)).hideVaultCreationHint();
		verify(vaultListView).renderVaultList(asList(AN_UNLOCKED_VAULT_MODEL, ANOTHER_VAULT_MODEL_WITH_CLOUD));
	}

	@Test
	public void testDeleteVault() {
		ArgumentCaptor<ResultHandler<Long>> captor = ArgumentCaptor.forClass(ResultHandler.class);

		when(deleteVaultUseCase.withVault(AN_UNLOCKED_VAULT_MODEL.toVault())) //
				.thenReturn(deleteVaultUseCaseLauncher);

		inTest.deleteVault(AN_UNLOCKED_VAULT_MODEL);

		verify(deleteVaultUseCaseLauncher)//
				.run(captor.capture());
		captor.getValue().onSuccess(AN_UNLOCKED_VAULT_MODEL.getVaultId());
		verify(vaultListView).deleteVaultFromAdapter(AN_UNLOCKED_VAULT_MODEL.getVaultId());
	}

	@Test
	public void testRenameVaultWithSuccess() {
		ArgumentCaptor<ResultHandler<Vault>> captor = ArgumentCaptor.forClass(ResultHandler.class);

		when(renameVaultUseCase.withVault(AN_UNLOCKED_VAULT_MODEL.toVault())) //
				.thenReturn(renameVaultUseCaseLauncher);
		when(renameVaultUseCaseLauncher.andNewVaultName(A_NEW_VAULT_NAME)).thenReturn(renameVaultUseCaseLauncher);

		inTest.renameVault(AN_UNLOCKED_VAULT_MODEL, A_NEW_VAULT_NAME);

		verify(renameVaultUseCaseLauncher).run(captor.capture());
		captor.getValue().onSuccess(A_VAULT_WITH_NEW_NAME);
		verify(vaultListView).renameVault(A_VAULT_MODEL_WITH_NEW_NAME);
		verify(vaultListView).closeDialog();
	}

	@Test
	public void testRenameVaultWithError() {
		ArgumentCaptor<ResultHandler<Vault>> captor = ArgumentCaptor.forClass(ResultHandler.class);

		when(renameVaultUseCase.withVault(AN_UNLOCKED_VAULT_MODEL.toVault())) //
				.thenReturn(renameVaultUseCaseLauncher);
		when(renameVaultUseCaseLauncher.andNewVaultName(A_NEW_VAULT_NAME)).thenReturn(renameVaultUseCaseLauncher);

		inTest.renameVault(AN_UNLOCKED_VAULT_MODEL, A_NEW_VAULT_NAME);

		verify(renameVaultUseCaseLauncher).run(captor.capture());
		captor.getValue().onError(AN_EXCEPTION);

		verify(authenticationExceptionHandler)//
				.handleAuthenticationException(Mockito.any(), //
						Mockito.any(), //
						Mockito.any());
	}

}
