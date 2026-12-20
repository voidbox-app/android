package org.cryptomator.domain.usecases.cloud;

import android.content.Context;

import org.cryptomator.domain.CloudFile;
import org.cryptomator.domain.CloudFolder;
import org.cryptomator.domain.exception.BackendException;
import org.cryptomator.domain.exception.CancellationException;
import org.cryptomator.domain.exception.FatalBackendException;
import org.cryptomator.domain.exception.MissingCryptorException;
import org.cryptomator.domain.exception.authentication.AuthenticationException;
import org.cryptomator.domain.exception.authentication.WebDavServerNotFoundException;
import org.cryptomator.domain.repository.CloudContentRepository;
import org.cryptomator.domain.usecases.ProgressAware;
import org.cryptomator.generator.Parameter;
import org.cryptomator.generator.UseCase;
import org.cryptomator.util.ExceptionUtil;

import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import timber.log.Timber;

import static java.io.File.createTempFile;

@UseCase
class UploadFiles {

	private static final int EOF = -1;

	private final Context context;
	private final CloudContentRepository cloudContentRepository;
	private final CloudFolder parent;
	private final List<UploadFile> files;

	private volatile boolean cancelled;
	private final Flag cancelledFlag = new Flag() {
		@Override
		public boolean get() {
			return cancelled;
		}
	};

	public UploadFiles(Context context, //
			CloudContentRepository cloudContentRepository, //
			@Parameter CloudFolder parent, //
			@Parameter List<UploadFile> files) {
		this.context = context;
		this.cloudContentRepository = cloudContentRepository;
		this.parent = parent;
		this.files = files;
	}

	public void onCancel() {
		cancelled = true;
	}

	/**
	 * A file that fails doesn't stop the files after it, unless the failure concerns all of them: the upload was
	 * cancelled, the vault was locked, the sign-in was lost or the connection to the server failed. After a failed
	 * connection the remaining files are reported as failed; the other three end the upload with the exception, as does
	 * the failure of the only file.
	 */
	public UploadResult execute(ProgressAware<UploadState> progressAware) throws BackendException {
		cancelled = false;
		try {
			return upload(progressAware);
		} catch (BackendException | RuntimeException e) {
			if (cancelled) {
				throw new CancellationException(e);
			} else {
				throw e;
			}
		}
	}

	private UploadResult upload(ProgressAware<UploadState> progressAware) throws BackendException {
		List<CloudFile> uploaded = new ArrayList<>();
		List<FailedUpload> failed = new ArrayList<>();
		FailedUpload failureOfPreviousFile = null;
		for (int i = 0; i < files.size(); i++) {
			UploadFile file = files.get(i);
			try {
				uploaded.add(upload(file, progressAware));
				failureOfPreviousFile = null;
			} catch (Exception e) {
				if (files.size() == 1 || cancelled || endsUpload(e)) {
					throw rethrowable(e);
				}
				Timber.tag("UploadFiles").w(e, "A file of %d wasn't uploaded", files.size());
				UploadFailure failure = UploadFailure.of(e);
				if (failure.getKind().stopsUpload()) {
					if (lostWithTheNetwork(failureOfPreviousFile, failure)) {
						failed.remove(failureOfPreviousFile);
						failed.add(new FailedUpload(failureOfPreviousFile.getFileName(), failure));
					}
					for (UploadFile notUploaded : files.subList(i, files.size())) {
						failed.add(new FailedUpload(notUploaded.getFileName(), failure));
					}
					break;
				}
				failureOfPreviousFile = new FailedUpload(file.getFileName(), failure);
				failed.add(failureOfPreviousFile);
			}
		}
		return new UploadResult(uploaded, failed);
	}

	/**
	 * The file in work failed with a broken connection that wasn't reported as a missing network, and the file directly
	 * after it found the network missing: both failed for the same reason.
	 */
	private static boolean lostWithTheNetwork(FailedUpload failureOfPreviousFile, UploadFailure failure) {
		return failure.getKind() == UploadFailure.Kind.NO_NETWORK //
				&& failureOfPreviousFile != null //
				&& failureOfPreviousFile.getFailure().getKind() == UploadFailure.Kind.CONNECTION_BROKE;
	}

	private boolean endsUpload(Exception e) {
		return ExceptionUtil.contains(e, CancellationException.class) //
				|| ExceptionUtil.contains(e, MissingCryptorException.class) //
				|| lostSignIn(e);
	}

	// a server that isn't found is reported as a failed sign-in as well, but says nothing about the sign-in
	private boolean lostSignIn(Exception e) {
		return ExceptionUtil.contains(e, AuthenticationException.class) //
				&& !ExceptionUtil.contains(e, WebDavServerNotFoundException.class);
	}

	// code written in Kotlin may throw checked exceptions that aren't declared
	private RuntimeException rethrowable(Exception e) throws BackendException {
		if (e instanceof BackendException) {
			throw (BackendException) e;
		}
		return e instanceof RuntimeException ? (RuntimeException) e : new FatalBackendException(e);
	}

	private CloudFile upload(UploadFile uploadFile, ProgressAware<UploadState> progressAware) throws BackendException {
		DataSource dataSource = uploadFile.getDataSource();
		if (dataSource.size(context) != null) {
			return upload(uploadFile, dataSource, progressAware);
		} else {
			File file = copyDataToFile(dataSource);
			try {
				return upload(uploadFile, FileBasedDataSource.from(file), progressAware);
			} finally {
				file.delete();
			}
		}
	}

	private CloudFile upload(UploadFile uploadFile, DataSource dataSource, ProgressAware<UploadState> progressAware) throws BackendException {
		return writeCloudFile( //
				uploadFile.getFileName(), //
				CancelAwareDataSource.wrap(dataSource, cancelledFlag), //
				uploadFile.getReplacing(), //
				progressAware);
	}

	private File copyDataToFile(DataSource dataSource) {
		File dir = context.getCacheDir();
		File target;
		try {
			target = createTempFile("upload", "tmp", dir);
		} catch (IOException e) {
			throw new FatalBackendException(e);
		}
		try {
			InputStream in = CancelAwareDataSource.wrap(dataSource, cancelledFlag).open(context);
			OutputStream out = new FileOutputStream(target);
			copy(in, out);
			dataSource.modifiedDate(context).ifPresent(value -> target.setLastModified(value.getTime()));
			return target;
		} catch (IOException e) {
			target.delete();
			throw new FatalBackendException(e);
		} catch (RuntimeException e) {
			// a cancelled or failed copy must not leave a part of the file behind
			target.delete();
			throw e;
		}
	}

	private CloudFile writeCloudFile(String fileName, CancelAwareDataSource dataSource, boolean replacing, ProgressAware<UploadState> progressAware) throws BackendException {
		Long size = dataSource.size(context);
		CloudFile source = cloudContentRepository.file(parent, fileName, size);
		return cloudContentRepository.write( //
				source, //
				dataSource, //
				progressAware, //
				replacing, //
				size);
	}

	private void copy(InputStream in, OutputStream out) throws IOException {
		byte[] buffer = new byte[4096];
		try {
			while (copyDidNotReachEof(in, out, buffer)) {
				// empty
			}
		} finally {
			closeQuietly(in);
			closeQuietly(out);
		}
	}

	private boolean copyDidNotReachEof(InputStream in, OutputStream out, byte[] buffer) throws IOException {
		int read = in.read(buffer);
		if (read == EOF) {
			return false;
		} else {
			out.write(buffer, 0, read);
			return true;
		}
	}

	private void closeQuietly(Closeable closeable) {
		if (closeable != null) {
			try {
				closeable.close();
			} catch (IOException e) {
				// ignore
			}
		}
	}

}
