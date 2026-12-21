package com.epam.carrepair.service.storage;

import java.io.InputStream;
import java.util.Optional;

/**
 * Port for storing uploaded files. The caller never chooses where a file goes: the implementation generates the
 * name, so a client-supplied file name has no way in. Files are addressed by the opaque key that {@link #store}
 * returns; the key is what a database row keeps.
 */
public interface FileStorageService {

	/**
	 * Stores the content under a newly generated key. The content must be a supported image (recognised from its
	 * bytes) within the size limit; nothing is left behind when it is not. The stream is read but not closed.
	 *
	 * @throws InvalidFileException if the content is empty or not a supported image
	 * @throws FileTooLargeException if the content exceeds the size limit
	 * @throws StorageException if the file cannot be written
	 */
	StoredFile store(InputStream content);

	/**
	 * Reads a stored file.
	 *
	 * @return the content, or empty when no file exists under the key
	 * @throws StorageException if the key is not one this storage generated, or the file cannot be read
	 */
	Optional<StoredContent> read(String key);

	/**
	 * Deletes a stored file. Deleting a file that does not exist is not an error.
	 *
	 * @throws StorageException if the key is not one this storage generated, or the file cannot be deleted
	 */
	void delete(String key);

}
