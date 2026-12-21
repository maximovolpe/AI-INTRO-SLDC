package com.epam.carrepair.service;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.service.storage.FileStorageService;
import com.epam.carrepair.service.storage.FileTooLargeException;
import com.epam.carrepair.service.storage.InvalidFileException;
import com.epam.carrepair.service.storage.StorageException;
import com.epam.carrepair.service.storage.StoredContent;
import com.epam.carrepair.service.storage.StoredFile;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The transaction is simulated by turning on transaction synchronization by hand and calling
 * {@code afterCompletion} the way the transaction manager does when it commits or rolls back. The same flow runs
 * against a real transaction and real files in {@code VehiclePhotoIT}.
 */
@ExtendWith(MockitoExtension.class)
class VehiclePhotoServiceTest {

	private static final String OLD_KEY = "11111111-1111-4111-8111-111111111111.png";
	private static final String NEW_KEY = "22222222-2222-4222-8222-222222222222.jpg";

	@Mock
	private VehicleService vehicleService;
	@Mock
	private VehicleRepository vehicles;
	@Mock
	private FileStorageService storage;
	@Mock
	private CurrentActor actor;

	private VehiclePhotoService service;
	private final InputStream content = new ByteArrayInputStream(new byte[] {1, 2, 3});

	@BeforeEach
	void createService() {
		service = new VehiclePhotoService(vehicleService, vehicles, storage, actor);
		TransactionSynchronizationManager.initSynchronization();
	}

	@AfterEach
	void clearSynchronization() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	// replace

	@Test
	void storesTheFileThenPointsTheVehicleAtItAndDeletesTheOldFileOnlyAfterCommit() {
		Vehicle vehicle = vehicleWithPhoto(OLD_KEY);
		asAdmin(vehicle);
		when(storage.store(content)).thenReturn(new StoredFile(NEW_KEY, "image/jpeg", 3));

		service.replace(7L, content);

		assertThat(vehicle.getPhotoPath()).isEqualTo(NEW_KEY);
		verify(vehicles).flush();
		verify(storage, never()).delete(any());

		complete(TransactionSynchronization.STATUS_COMMITTED);

		verify(storage).delete(OLD_KEY);
		verify(storage, never()).delete(NEW_KEY);
	}

	@Test
	void keepsTheNewFileAndDeletesNothingWhenTheVehicleHadNoPhoto() {
		Vehicle vehicle = vehicleWithPhoto(null);
		asAdmin(vehicle);
		when(storage.store(content)).thenReturn(new StoredFile(NEW_KEY, "image/jpeg", 3));

		service.replace(7L, content);
		complete(TransactionSynchronization.STATUS_COMMITTED);

		assertThat(vehicle.getPhotoPath()).isEqualTo(NEW_KEY);
		verify(storage, never()).delete(any());
	}

	@Test
	void deletesTheNewFileAndKeepsTheOldOneWhenTheTransactionRollsBack() {
		asAdmin(vehicleWithPhoto(OLD_KEY));
		when(storage.store(content)).thenReturn(new StoredFile(NEW_KEY, "image/jpeg", 3));

		service.replace(7L, content);
		complete(TransactionSynchronization.STATUS_ROLLED_BACK);

		verify(storage).delete(NEW_KEY);
		verify(storage, never()).delete(OLD_KEY);
	}

	@Test
	void deletesTheNewFileWhenTheUpdateFailsBetweenTheFileWriteAndTheCommit() {
		asAdmin(vehicleWithPhoto(OLD_KEY));
		when(storage.store(content)).thenReturn(new StoredFile(NEW_KEY, "image/jpeg", 3));
		doThrow(new OptimisticLockingFailureException("concurrent change")).when(vehicles).flush();

		assertThatThrownBy(() -> service.replace(7L, content)).isInstanceOf(OptimisticLockingFailureException.class);
		// The transaction manager rolls back because the exception leaves the @Transactional method.
		complete(TransactionSynchronization.STATUS_ROLLED_BACK);

		verify(storage).delete(NEW_KEY);
		verify(storage, never()).delete(OLD_KEY);
	}

	@Test
	void deletesNothingWhenTheOutcomeOfTheTransactionIsUnknown() {
		asAdmin(vehicleWithPhoto(OLD_KEY));
		when(storage.store(content)).thenReturn(new StoredFile(NEW_KEY, "image/jpeg", 3));

		service.replace(7L, content);
		complete(TransactionSynchronization.STATUS_UNKNOWN);

		verify(storage, never()).delete(any());
	}

	@Test
	void stillCompletesWhenTheOldFileCannotBeDeleted() {
		asAdmin(vehicleWithPhoto(OLD_KEY));
		when(storage.store(content)).thenReturn(new StoredFile(NEW_KEY, "image/jpeg", 3));
		doThrow(new StorageException("disk error")).when(storage).delete(OLD_KEY);

		service.replace(7L, content);

		complete(TransactionSynchronization.STATUS_COMMITTED);
		verify(storage).delete(OLD_KEY);
	}

	@Test
	void changesNothingAndRegistersNoCleanupWhenTheContentIsNotAnImage() {
		Vehicle vehicle = vehicleWithPhoto(OLD_KEY);
		asAdmin(vehicle);
		when(storage.store(content)).thenThrow(new InvalidFileException("not an image"));

		assertThatThrownBy(() -> service.replace(7L, content)).isInstanceOf(InvalidFileException.class);

		assertThat(vehicle.getPhotoPath()).isEqualTo(OLD_KEY);
		verifyNoInteractions(vehicles);
		assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
	}

	@Test
	void changesNothingWhenTheContentIsTooLarge() {
		Vehicle vehicle = vehicleWithPhoto(OLD_KEY);
		asAdmin(vehicle);
		when(storage.store(content)).thenThrow(new FileTooLargeException("too big"));

		assertThatThrownBy(() -> service.replace(7L, content)).isInstanceOf(FileTooLargeException.class);

		assertThat(vehicle.getPhotoPath()).isEqualTo(OLD_KEY);
		verify(storage, never()).delete(any());
	}

	@Test
	void refusesAnythingButAnAdminWithoutTouchingTheVehicleOrTheStorage() {
		when(actor.role()).thenReturn(Role.CUSTOMER);

		assertThatThrownBy(() -> service.replace(7L, content)).isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(vehicleService, storage, vehicles);
	}

	@Test
	void refusesToReplaceThePhotoOfADeletedVehicleBeforeStoringAnything() {
		when(actor.role()).thenReturn(Role.ADMIN);
		when(vehicleService.requireActive(7L)).thenThrow(new ConflictException("Vehicle 7 is deleted."));

		assertThatThrownBy(() -> service.replace(7L, content)).isInstanceOf(ConflictException.class);

		verifyNoInteractions(storage);
	}

	@Test
	void refusesToRunOutsideATransactionBeforeStoringAnything() {
		TransactionSynchronizationManager.clearSynchronization();

		assertThatThrownBy(() -> service.replace(7L, content)).isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(storage, vehicleService, vehicles);
	}

	// read

	@Test
	void readsThePhotoOfAVehicleTheCallerMayRead() {
		Vehicle vehicle = vehicleWithPhoto(OLD_KEY);
		when(vehicleService.requireReadable(7L)).thenReturn(vehicle);
		StoredContent stored = new StoredContent("image/png", new byte[] {9});
		when(storage.read(OLD_KEY)).thenReturn(Optional.of(stored));

		assertThat(service.read(7L)).isSameAs(stored);
	}

	@Test
	void reportsAVehicleWithoutAPhotoAsNotFound() {
		when(vehicleService.requireReadable(7L)).thenReturn(vehicleWithPhoto(null));

		assertThatThrownBy(() -> service.read(7L)).isInstanceOf(ResourceNotFoundException.class)
				.hasMessageContaining("no photo");

		verifyNoInteractions(storage);
	}

	@Test
	void reportsAPhotoWhoseFileIsMissingFromTheStorageAsNotFound() {
		when(vehicleService.requireReadable(7L)).thenReturn(vehicleWithPhoto(OLD_KEY));
		when(storage.read(OLD_KEY)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.read(7L)).isInstanceOf(ResourceNotFoundException.class);
	}

	@Test
	void doesNotReadTheStorageWhenTheAccessCheckDenies() {
		when(vehicleService.requireReadable(7L)).thenThrow(new AccessDeniedException("Access is denied"));

		assertThatThrownBy(() -> service.read(7L)).isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(storage);
	}

	private void asAdmin(Vehicle vehicle) {
		when(actor.role()).thenReturn(Role.ADMIN);
		when(vehicleService.requireActive(7L)).thenReturn(vehicle);
	}

	private static Vehicle vehicleWithPhoto(String key) {
		Customer owner = TestData.customer().build();
		Vehicle vehicle = TestData.vehicle(owner).build();
		vehicle.setPhotoPath(key);
		return vehicle;
	}

	private static void complete(int status) {
		for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
			synchronization.afterCompletion(status);
		}
	}

}
