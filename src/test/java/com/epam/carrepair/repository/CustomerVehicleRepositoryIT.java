package com.epam.carrepair.repository;

import java.time.Instant;
import java.util.List;

import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs against the test profile database (H2 in PostgreSQL mode, schema from the real Flyway migration) with
 * {@code ddl-auto=validate}, so a context that starts proves the mappings agree with the migration. Every test is
 * rolled back by the {@code @DataJpaTest} transaction.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CustomerVehicleRepositoryIT {

	private static final Instant DELETED_AT = TestData.NOW.plusSeconds(3600);

	private static final Sort BY_ID = Sort.by("id");

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private VehicleRepository vehicles;

	@Autowired
	private TestEntityManager entityManager;

	@Value("${spring.jpa.hibernate.ddl-auto}")
	private String ddlAuto;

	@Test
	void validatesTheMappingsAgainstTheMigration() {
		assertThat(ddlAuto).isEqualTo("validate");
	}

	@Test
	void savesAndLoadsACustomerWithItsVehicles() {
		Customer customer = customers.save(TestData.customer().build());
		vehicles.save(TestData.vehicle(customer).vin("VIN00000000000001").licensePlate("AAA-111").build());
		vehicles.save(TestData.vehicle(customer).vin("VIN00000000000002").licensePlate("BBB-222").mileage(120_500)
				.modelYear(null).color(null).build());
		flushAndClear();

		Customer loaded = customers.findById(customer.getId()).orElseThrow();
		Page<Vehicle> loadedVehicles = vehicles.findByCustomerIdAndDeletedFalse(customer.getId(),
				PageRequest.of(0, 10, BY_ID));

		assertThat(loaded.getFullName()).isEqualTo("Alice Example");
		assertThat(loaded.getEmail()).isEqualTo("alice@example.com");
		assertThat(loaded.getCreatedAt()).isEqualTo(TestData.NOW);
		assertThat(loaded.isDeleted()).isFalse();
		assertThat(loaded.getDeletedAt()).isNull();
		assertThat(loadedVehicles.getContent()).extracting(Vehicle::getVin)
				.containsExactly("VIN00000000000001", "VIN00000000000002");
		Vehicle second = loadedVehicles.getContent().get(1);
		assertThat(second.getMileage()).isEqualTo(120_500);
		assertThat(second.getModelYear()).isNull();
		assertThat(second.getColor()).isNull();
		assertThat(second.getCustomer().getId()).isEqualTo(customer.getId());
	}

	@Test
	void storesPhoneVinAndPlateInNormalisedForm() {
		Customer customer = customers.save(TestData.customer().phone("+34 (600) 111-222").build());
		Vehicle vehicle = vehicles.save(TestData.vehicle(customer).vin(" jtdkn3du0a0000001 ")
				.licensePlate("abc-1234").build());
		flushAndClear();

		assertThat(customers.findById(customer.getId()).orElseThrow().getPhone()).isEqualTo("+34600111222");
		Vehicle loaded = vehicles.findById(vehicle.getId()).orElseThrow();
		assertThat(loaded.getVin()).isEqualTo("JTDKN3DU0A0000001");
		assertThat(loaded.getLicensePlate()).isEqualTo("ABC-1234");
	}

	@Test
	void rejectsAVehicleWithAnExistingVin() {
		Customer customer = customers.save(TestData.customer().build());
		vehicles.save(TestData.vehicle(customer).vin("DUPLICATE0000000A").licensePlate("AAA-111").build());
		Vehicle duplicate = TestData.vehicle(customer).vin("DUPLICATE0000000A").licensePlate("BBB-222").build();

		assertThatThrownBy(() -> vehicles.saveAndFlush(duplicate)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsAnExistingVinWhenTheLowerCaseFormIsSaved() {
		Customer customer = customers.save(TestData.customer().build());
		vehicles.save(TestData.vehicle(customer).vin("DUPLICATE0000000A").licensePlate("AAA-111").build());
		Vehicle duplicate = TestData.vehicle(customer).vin("duplicate0000000a").licensePlate("BBB-222").build();

		assertThatThrownBy(() -> vehicles.saveAndFlush(duplicate)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsAVinThatBelongsToASoftDeletedVehicle() {
		Customer customer = customers.save(TestData.customer().build());
		Vehicle deleted = TestData.vehicle(customer).vin("RESERVED000000001").licensePlate("AAA-111").build();
		deleted.markDeleted(DELETED_AT);
		vehicles.saveAndFlush(deleted);
		Vehicle reused = TestData.vehicle(customer).vin("RESERVED000000001").licensePlate("BBB-222").build();

		assertThatThrownBy(() -> vehicles.saveAndFlush(reused)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void hidesSoftDeletedCustomersFromTheLiveQueriesButNotFromFindById() {
		Customer live = customers.save(TestData.customer().fullName("Live Customer").build());
		Customer gone = TestData.customer().fullName("Gone Customer").build();
		gone.markDeleted(DELETED_AT);
		customers.save(gone);
		flushAndClear();

		Page<Customer> page = customers.findAllByDeletedFalse(PageRequest.of(0, 10, BY_ID));

		assertThat(page.getContent()).extracting(Customer::getId).containsExactly(live.getId());
		assertThat(page.getTotalElements()).isEqualTo(1);
		assertThat(customers.findByIdAndDeletedFalse(gone.getId())).isEmpty();
		assertThat(customers.findByIdAndDeletedFalse(live.getId())).isPresent();
		Customer found = customers.findById(gone.getId()).orElseThrow();
		assertThat(found.isDeleted()).isTrue();
		assertThat(found.getDeletedAt()).isEqualTo(DELETED_AT);
	}

	@Test
	void hidesSoftDeletedVehiclesFromTheLiveQueriesButNotFromFindById() {
		Customer customer = customers.save(TestData.customer().build());
		Vehicle live = vehicles.save(TestData.vehicle(customer).vin("LIVE0000000000001").licensePlate("AAA-111")
				.build());
		Vehicle gone = TestData.vehicle(customer).vin("GONE0000000000001").licensePlate("BBB-222").build();
		gone.markDeleted(DELETED_AT);
		vehicles.save(gone);
		flushAndClear();

		Page<Vehicle> all = vehicles.findAllByDeletedFalse(PageRequest.of(0, 10, BY_ID));
		Page<Vehicle> ofCustomer = vehicles.findByCustomerIdAndDeletedFalse(customer.getId(),
				PageRequest.of(0, 10, BY_ID));

		assertThat(all.getContent()).extracting(Vehicle::getId).containsExactly(live.getId());
		assertThat(ofCustomer.getContent()).extracting(Vehicle::getId).containsExactly(live.getId());
		assertThat(ofCustomer.getTotalElements()).isEqualTo(1);
		assertThat(vehicles.findByIdAndDeletedFalse(gone.getId())).isEmpty();
		assertThat(vehicles.findByIdAndDeletedFalse(live.getId())).isPresent();
		assertThat(vehicles.findById(gone.getId())).isPresent().get().extracting(Vehicle::isDeleted).isEqualTo(true);
	}

	@Test
	void pagesTheLiveVehiclesOfACustomer() {
		Customer customer = customers.save(TestData.customer().build());
		for (int index = 1; index <= 3; index++) {
			vehicles.save(TestData.vehicle(customer).vin("PAGE000000000000" + index).licensePlate("PG-" + index)
					.build());
		}
		flushAndClear();

		Page<Vehicle> firstPage = vehicles.findByCustomerIdAndDeletedFalse(customer.getId(),
				PageRequest.of(0, 2, BY_ID));
		Page<Vehicle> secondPage = vehicles.findByCustomerIdAndDeletedFalse(customer.getId(),
				PageRequest.of(1, 2, BY_ID));

		assertThat(firstPage.getContent()).hasSize(2);
		assertThat(secondPage.getContent()).hasSize(1);
		assertThat(firstPage.getTotalElements()).isEqualTo(3);
		assertThat(firstPage.getTotalPages()).isEqualTo(2);
	}

	@Test
	void softDeletesAllLiveVehiclesOfTheCustomerAndNoOthers() {
		Customer owner = customers.save(TestData.customer().build());
		Customer other = customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());
		Vehicle first = vehicles.save(TestData.vehicle(owner).vin("OWNER00000000001A").licensePlate("AAA-111")
				.build());
		Vehicle second = vehicles.save(TestData.vehicle(owner).vin("OWNER00000000002A").licensePlate("BBB-222")
				.build());
		Vehicle othersVehicle = vehicles.save(TestData.vehicle(other).vin("OTHER00000000001A")
				.licensePlate("CCC-333").build());
		flushAndClear();

		int updated = vehicles.softDeleteByCustomerId(owner.getId(), DELETED_AT);

		assertThat(updated).isEqualTo(2);
		for (Long id : List.of(first.getId(), second.getId())) {
			Vehicle reloaded = vehicles.findById(id).orElseThrow();
			assertThat(reloaded.isDeleted()).isTrue();
			assertThat(reloaded.getDeletedAt()).isEqualTo(DELETED_AT);
			assertThat(reloaded.getVersion()).isEqualTo(1);
		}
		Vehicle untouched = vehicles.findById(othersVehicle.getId()).orElseThrow();
		assertThat(untouched.isDeleted()).isFalse();
		assertThat(untouched.getDeletedAt()).isNull();
		assertThat(vehicles.findByCustomerIdAndDeletedFalse(owner.getId(), PageRequest.of(0, 10)).getContent())
				.isEmpty();
	}

	@Test
	void keepsTheOriginalDeletionTimeOfAVehicleThatWasAlreadyDeleted() {
		Customer owner = customers.save(TestData.customer().build());
		Vehicle alreadyDeleted = TestData.vehicle(owner).vin("EARLY0000000000A1").licensePlate("AAA-111").build();
		alreadyDeleted.markDeleted(TestData.NOW);
		vehicles.save(alreadyDeleted);
		Vehicle live = vehicles.save(TestData.vehicle(owner).vin("LATE00000000000A1").licensePlate("BBB-222")
				.build());
		flushAndClear();

		int updated = vehicles.softDeleteByCustomerId(owner.getId(), DELETED_AT);

		assertThat(updated).isEqualTo(1);
		assertThat(vehicles.findById(alreadyDeleted.getId()).orElseThrow().getDeletedAt()).isEqualTo(TestData.NOW);
		assertThat(vehicles.findById(live.getId()).orElseThrow().getDeletedAt()).isEqualTo(DELETED_AT);
	}

	@Test
	void softDeletingTheVehiclesOfACustomerWithoutVehiclesChangesNothing() {
		Customer customer = customers.save(TestData.customer().build());

		assertThat(vehicles.softDeleteByCustomerId(customer.getId(), DELETED_AT)).isZero();
	}

	@Test
	void movesAVehicleToTheNewOwnerOnly() {
		Customer previous = customers.save(TestData.customer().build());
		Customer next = customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());
		Vehicle vehicle = vehicles.save(TestData.vehicle(previous).build());
		flushAndClear();

		Vehicle managed = vehicles.findById(vehicle.getId()).orElseThrow();
		managed.setCustomer(customers.getReferenceById(next.getId()));
		flushAndClear();

		PageRequest firstPage = PageRequest.of(0, 10, BY_ID);
		assertThat(vehicles.findByCustomerIdAndDeletedFalse(previous.getId(), firstPage).getContent()).isEmpty();
		assertThat(vehicles.findByCustomerIdAndDeletedFalse(next.getId(), firstPage).getContent())
				.extracting(Vehicle::getId).containsExactly(vehicle.getId());
		assertThat(vehicles.findById(vehicle.getId()).orElseThrow().getCustomer().getId()).isEqualTo(next.getId());
	}

	@Test
	void incrementsTheVersionOnEveryUpdate() {
		Customer customer = customers.save(TestData.customer().build());
		flushAndClear();
		assertThat(customers.findById(customer.getId()).orElseThrow().getVersion()).isZero();

		Customer managed = customers.findById(customer.getId()).orElseThrow();
		managed.setFullName("Alice Renamed");
		flushAndClear();

		Customer reloaded = customers.findById(customer.getId()).orElseThrow();
		assertThat(reloaded.getFullName()).isEqualTo("Alice Renamed");
		assertThat(reloaded.getVersion()).isEqualTo(1);
	}

	private void flushAndClear() {
		entityManager.flush();
		entityManager.clear();
	}

}
