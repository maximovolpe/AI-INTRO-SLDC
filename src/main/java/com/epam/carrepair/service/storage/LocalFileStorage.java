package com.epam.carrepair.service.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Stores files in one flat directory on the local disk. Safety rules kept here:
 * <ul>
 * <li>The stored name is {@code <random UUID>.<extension>}; the extension comes from the detected image format. No
 * client-supplied name, path or content type is ever used, so path traversal has nothing to work with.</li>
 * <li>Every key that is read or deleted must match the generated shape exactly and resolve to a direct child of the
 * root; anything else (separators, {@code ..}, absolute paths, drive letters) is refused before the file system is
 * touched.</li>
 * <li>The format is recognised from the first bytes (PNG, JPEG, WebP). The bytes after the signature are not parsed,
 * which is safe because the content type served is fixed per format and never derived from the content: a file that
 * only starts like an image is delivered as an image and nothing else.</li>
 * <li>At most {@link StorageProperties#maxFileSize()} bytes are accepted. The content is first written to a
 * {@code .part} file in the root and moved into place atomically only when complete, so a rejected or interrupted
 * upload leaves no partial file under a real key. A {@code .part} file left by a crash is never addressable.</li>
 * </ul>
 */
@Component
@EnableConfigurationProperties(StorageProperties.class)
public class LocalFileStorage implements FileStorageService {

	private static final Logger LOG = LoggerFactory.getLogger(LocalFileStorage.class);

	private static final Pattern KEY = Pattern
			.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(png|jpg|webp)");
	private static final int BUFFER_SIZE = 8192;

	private final Path root;
	private final long maxBytes;

	public LocalFileStorage(StorageProperties properties) {
		this.root = properties.rootPath();
		this.maxBytes = properties.maxFileSize().toBytes();
	}

	@Override
	public StoredFile store(InputStream content) {
		Objects.requireNonNull(content, "content");
		byte[] header = new byte[ImageType.HEADER_LENGTH];
		int headerLength = readHeader(content, header);
		if (headerLength == 0) {
			throw new InvalidFileException("The file is empty.");
		}
		ImageType type = ImageType.detect(header, headerLength)
				.orElseThrow(() -> new InvalidFileException("The file is not a supported image. Allowed: PNG, JPEG, WebP."));

		Path temp = null;
		try {
			Files.createDirectories(root);
			temp = Files.createTempFile(root, "upload-", ".part");
			long size = writeBounded(header, headerLength, content, temp);
			String key = UUID.randomUUID() + "." + type.extension();
			Files.move(temp, resolve(key), StandardCopyOption.ATOMIC_MOVE);
			temp = null;
			LOG.debug("Stored file {} ({} bytes, {})", key, size, type.contentType());
			return new StoredFile(key, type.contentType(), size);
		}
		catch (IOException ex) {
			throw new StorageException("The file could not be stored.", ex);
		}
		finally {
			discard(temp);
		}
	}

	@Override
	public Optional<StoredContent> read(String key) {
		Path file = resolve(key);
		ImageType type = typeOf(key);
		try {
			if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
				return Optional.empty();
			}
			return Optional.of(new StoredContent(type.contentType(), Files.readAllBytes(file)));
		}
		catch (NoSuchFileException ex) {
			return Optional.empty();
		}
		catch (IOException ex) {
			throw new StorageException("The file could not be read.", ex);
		}
	}

	@Override
	public void delete(String key) {
		Path file = resolve(key);
		try {
			Files.deleteIfExists(file);
		}
		catch (IOException ex) {
			throw new StorageException("The file could not be deleted.", ex);
		}
	}

	private static int readHeader(InputStream content, byte[] header) {
		try {
			return content.readNBytes(header, 0, header.length);
		}
		catch (IOException ex) {
			throw new StorageException("The upload could not be read.", ex);
		}
	}

	/** Copies the header and the rest of the stream to the file; refuses the content once it exceeds the limit. */
	private long writeBounded(byte[] header, int headerLength, InputStream content, Path target) throws IOException {
		long total = headerLength;
		requireWithinLimit(total);
		try (OutputStream out = Files.newOutputStream(target)) {
			out.write(header, 0, headerLength);
			byte[] buffer = new byte[BUFFER_SIZE];
			int read;
			while ((read = content.read(buffer)) != -1) {
				total += read;
				requireWithinLimit(total);
				out.write(buffer, 0, read);
			}
		}
		return total;
	}

	private void requireWithinLimit(long total) {
		if (total > maxBytes) {
			throw new FileTooLargeException("The file is larger than the limit of " + maxBytes + " bytes.");
		}
	}

	/** Maps a key to a file directly inside the root, or refuses it. The key is not echoed in the message. */
	private Path resolve(String key) {
		if (key == null || !KEY.matcher(key).matches()) {
			throw new StorageException("Invalid storage key.");
		}
		Path file = root.resolve(key).normalize();
		if (!root.equals(file.getParent())) {
			throw new StorageException("Invalid storage key.");
		}
		return file;
	}

	private static ImageType typeOf(String key) {
		Matcher matcher = KEY.matcher(key);
		if (!matcher.matches()) {
			throw new StorageException("Invalid storage key.");
		}
		return ImageType.ofExtension(matcher.group(1)).orElseThrow(() -> new StorageException("Invalid storage key."));
	}

	private static void discard(Path temp) {
		if (temp == null) {
			return;
		}
		try {
			Files.deleteIfExists(temp);
		}
		catch (IOException ex) {
			LOG.warn("Could not remove the incomplete upload file {}", temp.getFileName(), ex);
		}
	}

}
