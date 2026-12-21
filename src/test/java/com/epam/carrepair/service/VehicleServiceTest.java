package com.epam.carrepair.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.VehicleRequest;
import com.epam.carrepair.service.dto.VehicleResponse;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VehicleServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-17T09:30:00Z");
	private static final String VIN = "JTDKN3DU0A0000001";
	private static final String OTHER_VIN = "WVWZZZ1JZ3W386752";

	@Mock
	private VehicleRepository vehicles;
	@Mock
	private CustomerService customerService;
	@Mock
	private CurrentActor actor;

	private VehicleService service;

	@BeforeEach
	void createService() {
		service = new VehicleService(vehicles, customerService, actor, Clock.fixed(NOW, ZoneOffset.UTC));
	}

	// create

	@Test
	void createsAVehicleForALockedActiveOwnerWithNormalisedVinAndPlate() {
		Customer owner = customer(1L, false);
		when(customerService.requireActiveForUpdate(1L)).thenReturn(owner);
		when(vehicles.findByVin(VIN)).thenReturn(Optional.empty());
		when(vehicles.saveAndFlush(any(Vehicle.class))).thenAnswer(call -> call.getArgument(0));

		VehicleResponse response = service.create(
				request(1L, "  Toyota ", " Corolla", 2018, " jtdkn3du0a0000001 ", " abc-123 ", 85_000, "  Blue "));

		ArgumentCaptor<Vehicle> saved = ArgumentCaptor.forClass(Vehicle.class);
		verify(vehicles).saveAndFlush(saved.capture());
		Vehicle vehicle = saved.getValue();
		assertThat(vehicle.getCustomer()).isSameAs(owner);
		assertThat(vehicle.getMake()).isEqualTo("Toyota");
		assertThat(vehicle.getModel()).isEqualTo("Corolla");
		assertThat(vehicle.getVin()).isEqualTo(VIN);
		assertThat(vehicle.getLicensePlate()).isEqualTo("ABC-123");
		assertThat(vehicle.getModelYear()).isEqualTo(2018);
		assertThat(vehicle.getMileage()).isEqualTo(85_000);
		assertThat(vehicle.getColor()).isEqualTo("Blue");
		assertThat(vehicle.isDeleted()).isFalse();
		assertThat(response.customerId()).isEqualTo(1L);
		assertThat(response.vin()).isEqualTo(VIN);
	}

	@Test
	void storesABlankColorAndAMissingYearAsNone() {
		when(customerService.requireActiveForUpdate(1L)).thenReturn(customer(1L, false));
		when(vehicles.saveAndFlush(any(Vehicle.class))).thenAnswer(call -> call.getArgument(0));

		VehicleResponse response = service.create(request(1L, "Toyota", "Corolla", null, VIN, "ABC-123", 0, "   "));

		assertThat(response.color()).isNull();
		assertThat(response.modelYear()).isNull();
		assertThat(response.mileage()).isZero();
	}

	@Test
	void refusesADuplicateVinOfALiveVehicleWithAConflictAndSavesNothing() {
		when(customerService.requireActiveForUpdate(1L)).thenReturn(customer(1L, false));
		when(vehicles.findByVin(VIN)).thenReturn(Optional.of(vehicle(5L, customer(2L, false), VIN, false)));

		assertThatThrownBy(() -> service.create(request(1L, "Toyota", "Corolla", 2018, VIN, "ABC-123", 0, null)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("already exists")
				.hasMessageContaining(VIN);

		verify(vehicles, never()).saveAndFlush(any());
	}

	@Test
	void refusesTheVinOfASoftDeletedVehicleWithAnExplicitDetail() {
		when(customerService.requireActiveForUpdate(1L)).thenReturn(customer(1L, false));
		when(vehicles.findByVin(VIN)).thenReturn(Optional.of(vehicle(5L, customer(2L, false), VIN, true)));

		assertThatThrownBy(() -> service.create(request(1L, "Toyota", "Corolla", 2018, VIN, "ABC-123", 0, null)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("deleted vehicle")
				.hasMessageContaining("reserved");

		verify(vehicles, never()).saveAndFlush(any());
	}

	@Test
	void looksUpTheVinInItsNormalisedForm() {
		when(customerService.requireActiveForUpdate(1L)).thenReturn(customer(1L, false));
		when(vehicles.findByVin(VIN)).thenReturn(Optional.of(vehicle(5L, customer(2L, false), VIN, false)));

		assertThatThrownBy(() -> service.create(
				request(1L, "Toyota", "Corolla", 2018, "  jtdkn3du0a0000001", "ABC-123", 0, null)))
				.isInstanceOf(ConflictException.class);
	}

	@Test
	void refusesAVehicleForAnUnknownOrDeletedOwnerAndSavesNothing() {
		when(customerService.requireActiveForUpdate(404L)).thenThrow(ResourceNotFoundException.of("Customer", 404L));
		when(customerService.requireActiveForUpdate(3L)).thenThrow(new ConflictException("Customer 3 is deleted."));

		assertThatThrownBy(() -> service.create(request(404L, "Toyota", "Corolla", 2018, VIN, "ABC-123", 0, null)))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.create(request(3L, "Toyota", "Corolla", 2018, VIN, "ABC-123", 0, null)))
				.isInstanceOf(ConflictException.class);

		verifyNoInteractions(vehicles);
	}

	// list

	@Test
	void listsAllLiveVehiclesForAnAdminWithAStableSort() {
		when(actor.role()).thenReturn(Role.ADMIN);
		when(vehicles.findAllByDeletedFalse(any(Pageable.class)))
				.thenReturn(new PageImpl<>(List.of(vehicle(1L, customer(1L, false), VIN, false)), PageRequest.of(0, 20), 41));

		PageResponse<VehicleResponse> page = service.list(null, PageRequest.of(0, 20, Sort.by("make")));

		ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
		verify(vehicles).findAllByDeletedFalse(pageable.capture());
		assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by("make").and(Sort.by("id")));
		assertThat(page.totalElements()).isEqualTo(41);
		assertThat(page.content()).extracting(VehicleResponse::vin).containsExactly(VIN);
	}

	@Test
	void filtersTheListOfAnAdminByCustomer() {
		when(actor.role()).thenReturn(Role.ADMIN);
		when(vehicles.findByCustomerIdAndDeletedFalse(eq(7L), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

		service.list(7L, PageRequest.of(0, 20));

		verify(vehicles).findByCustomerIdAndDeletedFalse(eq(7L), any(Pageable.class));
		verify(vehicles, never()).findAllByDeletedFalse(any());
	}

	@Test
	void listsOnlyTheOwnVehiclesForACustomer() {
		when(actor.role()).thenReturn(Role.CUSTOMER);
		when(actor.customerId()).thenReturn(1L);
		when(vehicles.findByCustomerIdAndDeletedFalse(eq(1L), any(Pageable.class)))
				.thenReturn(new PageImpl<>(List.of(vehicle(1L, customer(1L, false), VIN, false))));

		PageResponse<VehicleResponse> page = service.list(null, PageRequest.of(0, 20));

		assertThat(page.content()).hasSize(1);
		verify(vehicles, never()).findAllByDeletedFalse(any());
	}

	@Test
	void acceptsTheOwnCustomerIdAsAFilterForACustomer() {
		when(actor.role()).thenReturn(Role.CUSTOMER);
		when(actor.customerId()).thenReturn(1L);
		when(vehicles.findByCustomerIdAndDeletedFalse(eq(1L), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

		service.list(1L, PageRequest.of(0, 20));

		verify(vehicles).findByCustomerIdAndDeletedFalse(eq(1L), any(Pageable.class));
	}

	@Test
	void deniesACustomerWhoAsksForAnotherCustomersVehicles() {
		when(actor.role()).thenReturn(Role.CUSTOMER);
		when(actor.customerId()).thenReturn(1L);

		assertThatThrownBy(() -> service.list(2L, PageRequest.of(0, 20))).isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(vehicles);
	}

	@Test
	void deniesACustomerTokenThatCarriesNoCustomerId() {
		when(actor.role()).thenReturn(Role.CUSTOMER);
		when(actor.customerId()).thenReturn(null);

		assertThatThrownBy(() -> service.list(null, PageRequest.of(0, 20))).isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(vehicles);
	}

	@Test
	void deniesAMechanicEverywhere() {
		when(actor.role()).thenReturn(Role.MECHANIC);

		assertThatThrownBy(() -> service.list(null, PageRequest.of(0, 20))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.get(1L)).isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(vehicles);
	}

	// get

	@Test
	void returnsADeletedVehicleToAnAdminWithTheDeletedFlag() {
		when(actor.role()).thenReturn(Role.ADMIN);
		when(vehicles.findById(5L)).thenReturn(Optional.of(vehicle(5L, customer(1L, false), VIN, true)));

		VehicleResponse response = service.get(5L);

		assertThat(response.deleted()).isTrue();
		assertThat(response.deletedAt()).isEqualTo(NOW);
	}

	@Test
	void reportsAnUnknownVehicleToAnAdminAsNotFound() {
		when(actor.role()).thenReturn(Role.ADMIN);
		when(vehicles.findById(99L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.get(99L)).isInstanceOf(ResourceNotFoundException.class);
	}

	@Test
	void returnsALiveVehicleToItsCurrentOwner() {
		when(actor.role()).thenReturn(Role.CUSTOMER);
		when(actor.customerId()).thenReturn(1L);
		when(vehicles.findById(5L)).thenReturn(Optional.of(vehicle(5L, customer(1L, false), VIN, false)));

		assertThat(service.get(5L).id()).isEqualTo(5L);
	}

	@Test
	void requireReadableAppliesTheSameAccessRulesAndReturnsTheEntity() {
		Vehicle own = vehicle(5L, customer(1L, false), VIN, false);
		when(vehicles.findById(5L)).thenReturn(Optional.of(own));
		when(vehicles.findById(6L)).thenReturn(Optional.of(vehicle(6L, customer(2L, false), OTHER_VIN, false)));
		when(actor.role()).thenReturn(Role.CUSTOMER, Role.CUSTOMER, Role.ADMIN, Role.MECHANIC);
		when(actor.customerId()).thenReturn(1L);

		assertThat(service.requireReadable(5L)).isSameAs(own);
		assertThatThrownBy(() -> service.requireReadable(6L)).isInstanceOf(AccessDeniedException.class);
		assertThat(service.requireReadable(6L).getId()).isEqualTo(6L);
		assertThatThrownBy(() -> service.requireReadable(5L)).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void givesACustomerTheSameDenialForAnotherOwnersVehicleADeletedOneAndAnUnknownId() {
		when(actor.role()).thenReturn(Role.CUSTOMER);
		when(actor.customerId()).thenReturn(1L);
		when(vehicles.findById(5L)).thenReturn(Optional.of(vehicle(5L, customer(2L, false), VIN, false)));
		when(vehicles.findById(6L)).thenReturn(Optional.of(vehicle(6L, customer(1L, false), OTHER_VIN, true)));
		when(vehicles.findById(99L)).thenReturn(Optional.empty());

		for (Long id : List.of(5L, 6L, 99L)) {
			assertThatThrownBy(() -> service.get(id))
					.isInstanceOf(AccessDeniedException.class)
					.hasMessage("Access is denied");
		}
	}

	// update and ownership transfer

	@Test
	void replacesEveryFieldOnUpdateWithoutLockingTheOwnerWhenItDoesNotChange() {
		Vehicle vehicle = vehicle(5L, customer(1L, false), VIN, false);
		when(vehicles.findById(5L)).thenReturn(Optional.of(vehicle));
		when(vehicles.findByVin(OTHER_VIN)).thenReturn(Optional.empty());

		VehicleResponse response = service.update(5L,
				request(1L, " Volkswagen", "Golf ", 2003, OTHER_VIN.toLowerCase(), "xyz-9", 123_456, " Red"));

		assertThat(vehicle.getMake()).isEqualTo("Volkswagen");
		assertThat(vehicle.getModel()).isEqualTo("Golf");
		assertThat(vehicle.getVin()).isEqualTo(OTHER_VIN);
		assertThat(vehicle.getLicensePlate()).isEqualTo("XYZ-9");
		assertThat(vehicle.getModelYear()).isEqualTo(2003);
		assertThat(vehicle.getMileage()).isEqualTo(123_456);
		assertThat(vehicle.getColor()).isEqualTo("Red");
		assertThat(response.vin()).isEqualTo(OTHER_VIN);
		verifyNoInteractions(customerService);
	}

	@Test
	void doesNotLookUpTheVinWhenItIsUnchanged() {
		Vehicle vehicle = vehicle(5L, customer(1L, false), VIN, false);
		when(vehicles.findById(5L)).thenReturn(Optional.of(vehicle));

		service.update(5L, request(1L, "Toyota", "Corolla", 2018, VIN.toLowerCase(), "NEW-1", 90_000, null));

		verify(vehicles, never()).findByVin(any());
		assertThat(vehicle.getLicensePlate()).isEqualTo("NEW-1");
	}

	@Test
	void transfersTheVehicleToAnActiveNewOwnerAfterLockingIt() {
		Customer previous = customer(1L, false);
		Customer next = customer(2L, false);
		Vehicle vehicle = vehicle(5L, previous, VIN, false);
		when(vehicles.findById(5L)).thenReturn(Optional.of(vehicle));
		when(customerService.requireActiveForUpdate(2L)).thenReturn(next);

		VehicleResponse response = service.update(5L, request(2L, "Toyota", "Corolla", 2018, VIN, "ABC-1234", 85_000, null));

		assertThat(vehicle.getCustomer()).isSameAs(next);
		assertThat(response.customerId()).isEqualTo(2L);
	}

	@Test
	void refusesATransferToADeletedOrUnknownCustomerAndKeepsTheOwner() {
		Customer previous = customer(1L, false);
		Vehicle vehicle = vehicle(5L, previous, VIN, false);
		when(vehicles.findById(5L)).thenReturn(Optional.of(vehicle));
		when(customerService.requireActiveForUpdate(3L)).thenThrow(new ConflictException("Customer 3 is deleted."));
		when(customerService.requireActiveForUpdate(404L)).thenThrow(ResourceNotFoundException.of("Customer", 404L));

		assertThatThrownBy(() -> service.update(5L, request(3L, "Toyota", "Corolla", 2018, VIN, "ABC-1234", 85_000, null)))
				.isInstanceOf(ConflictException.class);
		assertThatThrownBy(() -> service.update(5L, request(404L, "Toyota", "Corolla", 2018, VIN, "ABC-1234", 85_000, null)))
				.isInstanceOf(ResourceNotFoundException.class);

		assertThat(vehicle.getCustomer()).isSameAs(previous);
	}

	@Test
	void refusesToUpdateOrTransferASoftDeletedVehicle() {
		Customer previous = customer(1L, false);
		Vehicle deleted = vehicle(5L, previous, VIN, true);
		when(vehicles.findById(5L)).thenReturn(Optional.of(deleted));

		assertThatThrownBy(() -> service.update(5L, request(2L, "Changed", "Model", 2018, VIN, "ABC-1234", 1, null)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("deleted");

		assertThat(deleted.getCustomer()).isSameAs(previous);
		assertThat(deleted.getMake()).isEqualTo("Toyota");
		verifyNoInteractions(customerService);
	}

	@Test
	void refusesAChangedVinThatAnotherVehicleHoldsEvenWhenThatOneIsDeleted() {
		Vehicle vehicle = vehicle(5L, customer(1L, false), VIN, false);
		when(vehicles.findById(5L)).thenReturn(Optional.of(vehicle));
		when(vehicles.findByVin(OTHER_VIN)).thenReturn(Optional.of(vehicle(6L, customer(2L, false), OTHER_VIN, true)));

		assertThatThrownBy(() -> service.update(5L, request(1L, "Toyota", "Corolla", 2018, OTHER_VIN, "ABC-1234", 1, null)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("reserved");

		assertThat(vehicle.getVin()).isEqualTo(VIN);
	}

	@Test
	void reportsAnUnknownVehicleOnUpdateAndDeleteAsNotFound() {
		when(vehicles.findById(99L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.update(99L, request(1L, "Toyota", "Corolla", 2018, VIN, "ABC-1234", 1, null)))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.delete(99L)).isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.requireActive(99L)).isInstanceOf(ResourceNotFoundException.class);
	}

	// delete

	@Test
	void softDeletesTheVehicleWithTheCurrentTime() {
		Vehicle vehicle = vehicle(5L, customer(1L, false), VIN, false);
		when(vehicles.findById(5L)).thenReturn(Optional.of(vehicle));

		service.delete(5L);

		assertThat(vehicle.isDeleted()).isTrue();
		assertThat(vehicle.getDeletedAt()).isEqualTo(NOW);
	}

	@Test
	void deletingTwiceIsIdempotentAndKeepsTheFirstDeletionTime() {
		Vehicle vehicle = vehicle(5L, customer(1L, false), VIN, false);
		Instant earlier = Instant.parse("2026-12-01T00:00:00Z");
		vehicle.markDeleted(earlier);
		when(vehicles.findById(5L)).thenReturn(Optional.of(vehicle));

		service.delete(5L);

		assertThat(vehicle.getDeletedAt()).isEqualTo(earlier);
		verify(vehicles).findById(5L);
		verifyNoMoreInteractions(vehicles);
	}

	// requireActive

	@Test
	void returnsTheLiveVehicleEntityFromRequireActiveAndRefusesADeletedOne() {
		Vehicle live = vehicle(5L, customer(1L, false), VIN, false);
		when(vehicles.findById(5L)).thenReturn(Optional.of(live));
		when(vehicles.findById(6L)).thenReturn(Optional.of(vehicle(6L, customer(1L, false), OTHER_VIN, true)));

		assertThat(service.requireActive(5L)).isSameAs(live);
		assertThatThrownBy(() -> service.requireActive(6L)).isInstanceOf(ConflictException.class);
	}

	@Test
	void takesTheLockingReadForRequireActiveForUpdateAndRefusesADeletedOrUnknownVehicle() {
		Vehicle live = vehicle(5L, customer(1L, false), VIN, false);
		when(vehicles.findByIdForUpdate(5L)).thenReturn(Optional.of(live));
		when(vehicles.findByIdForUpdate(6L)).thenReturn(Optional.of(vehicle(6L, customer(1L, false), OTHER_VIN, true)));
		when(vehicles.findByIdForUpdate(7L)).thenReturn(Optional.empty());

		assertThat(service.requireActiveForUpdate(5L)).isSameAs(live);
		assertThatThrownBy(() -> service.requireActiveForUpdate(6L)).isInstanceOf(ConflictException.class);
		assertThatThrownBy(() -> service.requireActiveForUpdate(7L)).isInstanceOf(ResourceNotFoundException.class);
		verify(vehicles, never()).findById(any());
	}

	// helpers

	private static VehicleRequest request(Long customerId, String make, String model, Integer year, String vin,
			String plate, Integer mileage, String color) {
		return new VehicleRequest(customerId, make, model, year, vin, plate, mileage, color);
	}

	private static Customer customer(Long id, boolean deleted) {
		Customer customer = TestData.customer().build();
		ReflectionTestUtils.setField(customer, "id", id);
		if (deleted) {
			customer.markDeleted(NOW);
		}
		return customer;
	}

	private static Vehicle vehicle(Long id, Customer owner, String vin, boolean deleted) {
		Vehicle vehicle = TestData.vehicle(owner).vin(vin).build();
		ReflectionTestUtils.setField(vehicle, "id", id);
		if (deleted) {
			vehicle.markDeleted(NOW);
		}
		return vehicle;
	}

}
