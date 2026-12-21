package com.epam.carrepair.service;

import java.io.InputStream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.service.storage.FileStorageService;
import com.epam.carrepair.service.storage.StoredContent;
import com.epam.carrepair.service.storage.StoredFile;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The photo of a vehicle, kept in the file storage; the vehicle row holds only the storage key. Rules kept here:
 * <ul>
 * <li>Only an ADMIN attaches or replaces a photo, and only on a vehicle that is not deleted. Reading uses
 * {@link VehicleService#requireReadable}, so a CUSTOMER gets the photo of a vehicle they own now and the same 403 as
 * for the vehicle itself otherwise; a MECHANIC gets nothing.</li>
 * <li>A file and a row cannot be updated atomically, so the order is: write the new file, point the row at it, and
 * clean up once the transaction has ended. If the transaction rolls back (a failed flush, a concurrent change of the
 * vehicle, a failure at commit) the new file is deleted and the row still names the old, intact file. If it commits,
 * the replaced file is deleted. Only a crash between the commit and that last delete can leave the old file behind;
 * an unreferenced file is harmless, an unreadable photo would not be.</li>
 * </ul>
 */
@Service
@Transactional
@RequiredArgsConstructor
public class VehiclePhotoService {

	private static final Logger LOG = LoggerFactory.getLogger(VehiclePhotoService.class);

	private final VehicleService vehicleService;
	private final VehicleRepository vehicles;
	private final FileStorageService storage;
	private final CurrentActor actor;

	/**
	 * Attaches the image to the vehicle, replacing the previous one. The stream is read but not closed.
	 *
	 * @throws com.epam.carrepair.service.storage.InvalidFileException if the content is not a supported image
	 * @throws com.epam.carrepair.service.storage.FileTooLargeException if the content exceeds the size limit
	 */
	public void replace(Long vehicleId, InputStream content) {
		requireTransaction();
		if (actor.role() != Role.ADMIN) {
			throw new AccessDeniedException("Access is denied");
		}
		Vehicle vehicle = vehicleService.requireActive(vehicleId);
		StoredFile stored = storage.store(content);
		releaseFilesWhenTheTransactionEnds(stored.key(), vehicle.getPhotoPath());
		vehicle.setPhotoPath(stored.key());
		// Flushed so a conflict with a concurrent change of the vehicle surfaces here, inside the handling above.
		vehicles.flush();
		LOG.info("Photo of vehicle {} replaced ({} bytes, {})", vehicleId, stored.size(), stored.contentType());
	}

	/**
	 * The photo of a vehicle the caller may read.
	 *
	 * @throws ResourceNotFoundException if the vehicle has no photo (the vehicle itself is already known to the caller)
	 */
	@Transactional(readOnly = true)
	public StoredContent read(Long vehicleId) {
		Vehicle vehicle = vehicleService.requireReadable(vehicleId);
		String key = vehicle.getPhotoPath();
		if (key == null) {
			throw new ResourceNotFoundException("Vehicle " + vehicleId + " has no photo");
		}
		return storage.read(key).orElseThrow(() -> {
			LOG.error("The photo file of vehicle {} is missing from the storage", vehicleId);
			return new ResourceNotFoundException("Vehicle " + vehicleId + " has no photo");
		});
	}

	/** The cleanup below hangs on the transaction, so without one a failure would leave an unreferenced file. */
	private static void requireTransaction() {
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			throw new IllegalStateException("A photo can only be replaced inside a transaction.");
		}
	}

	private void releaseFilesWhenTheTransactionEnds(String newKey, String previousKey) {
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCompletion(int status) {
				if (status == STATUS_COMMITTED) {
					deleteQuietly(previousKey);
				}
				else if (status == STATUS_ROLLED_BACK) {
					deleteQuietly(newKey);
				}
			}
		});
	}

	private void deleteQuietly(String key) {
		if (key == null) {
			return;
		}
		try {
			storage.delete(key);
		}
		catch (RuntimeException ex) {
			LOG.warn("Could not delete the unreferenced photo file {}", key, ex);
		}
	}

}
