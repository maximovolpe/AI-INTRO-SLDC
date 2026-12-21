package com.epam.carrepair.web;

import java.time.Clock;
import java.time.Year;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.support.TestData;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Rows are created inside the test transaction and rolled back, so no login is left behind for
 * {@code AdminBootstrapRunnerIT}, which expects an empty account table.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class VehicleControllerIT {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String VIN_1 = "JTDKN3DU0A0000001";
	private static final String VIN_2 = "WVWZZZ1JZ3W386752";
	private static final String VIN_3 = "1HGCM82633A004352";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JsonMapper json;
	@Autowired
	private Clock clock;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private UserAccountRepository accounts;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private WorkOrderRepository workOrders;

	private Employee admin;
	private String adminAuth;
	private Customer alice;
	private Customer bob;

	@BeforeEach
	void createAdministratorAndTwoCustomers() throws Exception {
		admin = employees.save(TestData.employee().fullName("Ada Admin").role(Role.ADMIN).build());
		accounts.save(UserAccount.forEmployee("ada", passwordEncoder.encode(PASSWORD), admin));
		adminAuth = bearer("ada");
		alice = customers.save(TestData.customer().fullName("Alice Example").phone("+34600111222").build());
		bob = customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());
	}

	// CRUD

	@Test
	void createsReadsUpdatesAndDeletesAVehicle() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/vehicles").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(vehicle(alice.getId(), "  jtdkn3du0a0000001 ", " abc-123 ")))
				.andExpect(status().isCreated())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.customerId").value(alice.getId()))
				.andExpect(jsonPath("$.make").value("Toyota"))
				.andExpect(jsonPath("$.model").value("Corolla"))
				.andExpect(jsonPath("$.modelYear").value(2018))
				.andExpect(jsonPath("$.vin").value(VIN_1))
				.andExpect(jsonPath("$.licensePlate").value("ABC-123"))
				.andExpect(jsonPath("$.mileage").value(85_000))
				.andExpect(jsonPath("$.color").value("Blue"))
				.andExpect(jsonPath("$.deleted").value(false))
				.andExpect(jsonPath("$.deletedAt").doesNotExist())
				.andReturn();
		int id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

		mockMvc.perform(get("/api/vehicles/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(id))
				.andExpect(jsonPath("$.vin").value(VIN_1));

		mockMvc.perform(put("/api/vehicles/{id}", id).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("customerId", alice.getId(), "make", "Volkswagen", "model", "Golf",
								"vin", VIN_2, "licensePlate", "xyz 9", "mileage", 90_500))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.make").value("Volkswagen"))
				.andExpect(jsonPath("$.vin").value(VIN_2))
				.andExpect(jsonPath("$.licensePlate").value("XYZ 9"))
				.andExpect(jsonPath("$.mileage").value(90_500))
				.andExpect(jsonPath("$.modelYear").doesNotExist())
				.andExpect(jsonPath("$.color").doesNotExist());

		mockMvc.perform(delete("/api/vehicles/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/api/vehicles/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.deleted").value(true));
	}

	@Test
	void reportsAnUnknownVehicleAsNotFoundForAnAdminOnEveryEndpointThatTakesAnId() throws Exception {
		mockMvc.perform(get("/api/vehicles/{id}", 999999).header("Authorization", adminAuth))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
		mockMvc.perform(put("/api/vehicles/{id}", 999999).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(alice.getId(), VIN_1, "ABC-1")))
				.andExpect(status().isNotFound());
		mockMvc.perform(delete("/api/vehicles/{id}", 999999).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());
	}

	@Test
	void rejectsAVehicleForAnUnknownOwnerWith404AndForADeletedOwnerWith409() throws Exception {
		mockMvc.perform(post("/api/vehicles").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(999999L, VIN_1, "ABC-1")))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));

		mockMvc.perform(delete("/api/customers/{id}", bob.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		mockMvc.perform(post("/api/vehicles").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(bob.getId(), VIN_1, "ABC-1")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		assertThat(vehicles.count()).isZero();
	}

	// validation

	@Test
	void listsEachInvalidFieldOnceAsAProblem() throws Exception {
		Map<String, Object> invalid = new LinkedHashMap<>();
		invalid.put("make", "   ");
		invalid.put("model", "Corolla");
		invalid.put("modelYear", 3000);
		invalid.put("vin", "TOOSHORT");
		invalid.put("licensePlate", "");
		invalid.put("mileage", -1);

		mockMvc.perform(post("/api/vehicles").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(invalid)))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors.length()").value(6))
				.andExpect(jsonPath("$.errors[0].field").value("customerId"))
				.andExpect(jsonPath("$.errors[1].field").value("licensePlate"))
				.andExpect(jsonPath("$.errors[2].field").value("make"))
				.andExpect(jsonPath("$.errors[3].field").value("mileage"))
				.andExpect(jsonPath("$.errors[4].field").value("modelYear"))
				.andExpect(jsonPath("$.errors[5].field").value("vin"));
		assertThat(vehicles.count()).isZero();
	}

	@ParameterizedTest(name = "VIN \"{0}\" is rejected")
	@ValueSource(strings = {"JTDKN3DU0A00000", "JTDKN3DU0A00000011", "JTDKN3DU0A000000I", "JTDKN3DU0A000000O",
			"JTDKN3DU0A000000Q", "JTDKN3DU0A0000-01"})
	void rejectsAMalformedVin(String vin) throws Exception {
		mockMvc.perform(post("/api/vehicles").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(alice.getId(), vin, "ABC-1")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("vin"))
				.andExpect(jsonPath("$.errors[0].message").isNotEmpty());
	}

	@Test
	void acceptsTheYearsFromNineteenHundredToNextYearAndRejectsTheOnesOutside() throws Exception {
		int nextYear = Year.now(clock).getValue() + 1;
		postWithYear(1900, VIN_1).andExpect(status().isCreated());
		postWithYear(nextYear, VIN_2).andExpect(status().isCreated())
				.andExpect(jsonPath("$.modelYear").value(nextYear));

		postWithYear(nextYear + 1, VIN_3).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("modelYear"))
				.andExpect(jsonPath("$.errors[0].message").value("must be between 1900 and " + nextYear));
		postWithYear(1899, VIN_3).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("modelYear"));
	}

	@Test
	void rejectsNegativeMileageAndAMissingMileage() throws Exception {
		Map<String, Object> negative = vehicleFields(alice.getId(), VIN_1, "ABC-1");
		negative.put("mileage", -5);
		mockMvc.perform(post("/api/vehicles").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(negative)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("mileage"));

		Map<String, Object> missing = vehicleFields(alice.getId(), VIN_1, "ABC-1");
		missing.remove("mileage");
		mockMvc.perform(post("/api/vehicles").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(missing)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("mileage"));
	}

	@Test
	void rejectsAnUpdateWithInvalidFields() throws Exception {
		Vehicle existing = vehicles.save(TestData.vehicle(alice).build());
		Map<String, Object> invalid = vehicleFields(alice.getId(), "bad", "");
		invalid.put("mileage", -1);

		mockMvc.perform(put("/api/vehicles/{id}", existing.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(invalid)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(3));
	}

	// VIN uniqueness

	@Test
	void refusesADuplicateVinWithAConflict() throws Exception {
		vehicles.save(TestData.vehicle(alice).vin(VIN_1).build());

		mockMvc.perform(post("/api/vehicles").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(bob.getId(), "jtdkn3du0a0000001", "ZZZ-1")))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"))
				.andExpect(jsonPath("$.detail").value("A vehicle with VIN " + VIN_1 + " already exists."));
		assertThat(vehicles.count()).isEqualTo(1);
	}

	@Test
	void keepsTheVinOfASoftDeletedVehicleReservedWithAnExplicitDetail() throws Exception {
		Vehicle old = vehicles.save(TestData.vehicle(alice).vin(VIN_1).build());
		mockMvc.perform(delete("/api/vehicles/{id}", old.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		mockMvc.perform(post("/api/vehicles").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(alice.getId(), VIN_1, "ABC-1")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("VIN " + VIN_1 + " belongs to a deleted vehicle and stays reserved."));
	}

	@Test
	void refusesChangingTheVinToOneThatAnotherVehicleUsesButAllowsKeepingItsOwn() throws Exception {
		Vehicle first = vehicles.save(TestData.vehicle(alice).vin(VIN_1).build());
		vehicles.save(TestData.vehicle(alice).vin(VIN_2).licensePlate("OTHER-1").build());

		mockMvc.perform(put("/api/vehicles/{id}", first.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(alice.getId(), VIN_2, "ABC-1234")))
				.andExpect(status().isConflict());
		mockMvc.perform(put("/api/vehicles/{id}", first.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(alice.getId(), VIN_1, "NEW-PLATE")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vin").value(VIN_1))
				.andExpect(jsonPath("$.licensePlate").value("NEW-PLATE"));
	}

	@Test
	void allowsTwoVehiclesWithTheSameLicensePlate() throws Exception {
		vehicles.save(TestData.vehicle(alice).vin(VIN_1).licensePlate("ABC-1234").build());

		mockMvc.perform(post("/api/vehicles").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(bob.getId(), VIN_2, "abc-1234")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.licensePlate").value("ABC-1234"));
	}

	// ownership transfer

	@Test
	void movesAVehicleToTheNewOwnerWhileItsWorkOrdersStayWithThePreviousOne() throws Exception {
		createLogin(alice, "alice");
		createLogin(bob, "bob");
		// Tokens issued before the transfer: scoping must follow the database, not the token.
		String aliceAuth = bearer("alice");
		String bobAuth = bearer("bob");
		Vehicle vehicle = vehicles.save(TestData.vehicle(alice).vin(VIN_1).build());
		WorkOrder order = workOrders.save(TestData.workOrder(alice, vehicle, admin));
		mockMvc.perform(get("/api/vehicles/{id}", vehicle.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isOk());
		mockMvc.perform(get("/api/vehicles/{id}", vehicle.getId()).header("Authorization", bobAuth))
				.andExpect(status().isForbidden());

		mockMvc.perform(put("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(bob.getId(), VIN_1, "ABC-1234")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customerId").value(bob.getId()));

		mockMvc.perform(get("/api/vehicles/{id}", vehicle.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
		mockMvc.perform(get("/api/vehicles").header("Authorization", aliceAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(0))
				.andExpect(jsonPath("$.content.length()").value(0));
		mockMvc.perform(get("/api/vehicles/{id}", vehicle.getId()).header("Authorization", bobAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vin").value(VIN_1));
		mockMvc.perform(get("/api/vehicles").header("Authorization", bobAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(vehicle.getId()));
		mockMvc.perform(get("/api/vehicles?customerId={id}", bob.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1));
		mockMvc.perform(get("/api/vehicles?customerId={id}", alice.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(0));

		assertThat(jdbc.queryForObject("select customer_id from vehicle where id = ?", Long.class, vehicle.getId()))
				.isEqualTo(bob.getId());
		assertThat(jdbc.queryForObject("select customer_id from work_order where id = ?", Long.class, order.getId()))
				.isEqualTo(alice.getId());
		assertThat(jdbc.queryForObject("select vehicle_id from work_order where id = ?", Long.class, order.getId()))
				.isEqualTo(vehicle.getId());
	}

	@Test
	void refusesATransferToADeletedUnknownCustomerAndKeepsTheOwner() throws Exception {
		Vehicle vehicle = vehicles.save(TestData.vehicle(alice).build());
		mockMvc.perform(delete("/api/customers/{id}", bob.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		mockMvc.perform(put("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(bob.getId(), VIN_1, "ABC-1234")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Customer " + bob.getId() + " is deleted."));
		mockMvc.perform(put("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(999999L, VIN_1, "ABC-1234")))
				.andExpect(status().isNotFound());

		mockMvc.perform(get("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.customerId").value(alice.getId()));
	}

	@Test
	void refusesToUpdateOrTransferASoftDeletedVehicle() throws Exception {
		Vehicle vehicle = vehicles.save(TestData.vehicle(alice).build());
		mockMvc.perform(delete("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		mockMvc.perform(put("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(bob.getId(), VIN_1, "ABC-1234")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		mockMvc.perform(get("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.customerId").value(alice.getId()))
				.andExpect(jsonPath("$.deleted").value(true));
	}

	// owner scoping

	@Test
	void letsACustomerListOnlyTheirOwnVehiclesAndRefusesAnotherCustomersVehicle() throws Exception {
		createLogin(alice, "alice");
		String aliceAuth = bearer("alice");
		Vehicle mine = vehicles.save(TestData.vehicle(alice).vin(VIN_1).licensePlate("AAA-1").build());
		Vehicle alsoMine = vehicles.save(TestData.vehicle(alice).vin(VIN_2).licensePlate("AAA-2").build());
		Vehicle theirs = vehicles.save(TestData.vehicle(bob).vin(VIN_3).licensePlate("BBB-1").build());

		mockMvc.perform(get("/api/vehicles?sort=licensePlate").header("Authorization", aliceAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(2))
				.andExpect(jsonPath("$.content[0].id").value(mine.getId()))
				.andExpect(jsonPath("$.content[1].id").value(alsoMine.getId()));
		mockMvc.perform(get("/api/vehicles?customerId={id}", alice.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(2));
		mockMvc.perform(get("/api/vehicles/{id}", mine.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vin").value(VIN_1));

		mockMvc.perform(get("/api/vehicles/{id}", theirs.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
		mockMvc.perform(get("/api/vehicles?customerId={id}", bob.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isForbidden());
	}

	@Test
	void doesNotLetACustomerTellAnotherCustomersVehicleFromAnUnknownOrDeletedOne() throws Exception {
		createLogin(alice, "alice");
		String aliceAuth = bearer("alice");
		Vehicle theirs = vehicles.save(TestData.vehicle(bob).vin(VIN_1).build());
		Vehicle ownButDeleted = vehicles.save(TestData.vehicle(alice).vin(VIN_2).build());
		mockMvc.perform(delete("/api/vehicles/{id}", ownButDeleted.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		String forTheirs = mockMvc.perform(get("/api/vehicles/{id}", theirs.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
		String forUnknown = mockMvc.perform(get("/api/vehicles/{id}", 999999).header("Authorization", aliceAuth))
				.andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
		String forDeleted = mockMvc.perform(get("/api/vehicles/{id}", ownButDeleted.getId())
				.header("Authorization", aliceAuth)).andExpect(status().isForbidden()).andReturn().getResponse()
				.getContentAsString();

		assertThat(JsonPath.<String>read(forUnknown, "$.detail")).isEqualTo(JsonPath.<String>read(forTheirs, "$.detail"));
		assertThat(JsonPath.<String>read(forDeleted, "$.detail")).isEqualTo(JsonPath.<String>read(forTheirs, "$.detail"));
		assertThat(JsonPath.<String>read(forUnknown, "$.type")).isEqualTo(JsonPath.<String>read(forTheirs, "$.type"));
		assertThat(forTheirs).doesNotContain(VIN_1);
	}

	@Test
	void showsAnAdminEveryLiveVehicleAndFiltersByCustomer() throws Exception {
		vehicles.save(TestData.vehicle(alice).vin(VIN_1).build());
		vehicles.save(TestData.vehicle(bob).vin(VIN_2).build());

		mockMvc.perform(get("/api/vehicles").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(2));
		mockMvc.perform(get("/api/vehicles?customerId={id}", bob.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].vin").value(VIN_2));
	}

	// soft delete

	@Test
	void hidesADeletedVehicleFromTheListsButStillReturnsItToAnAdminById() throws Exception {
		createLogin(alice, "alice");
		String aliceAuth = bearer("alice");
		Vehicle gone = vehicles.save(TestData.vehicle(alice).vin(VIN_1).build());
		Vehicle kept = vehicles.save(TestData.vehicle(alice).vin(VIN_2).build());

		mockMvc.perform(delete("/api/vehicles/{id}", gone.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		mockMvc.perform(get("/api/vehicles").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(kept.getId()));
		mockMvc.perform(get("/api/vehicles").header("Authorization", aliceAuth))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(kept.getId()));
		mockMvc.perform(get("/api/vehicles?customerId={id}", alice.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1));
		mockMvc.perform(get("/api/vehicles/{id}", gone.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(gone.getId()))
				.andExpect(jsonPath("$.vin").value(VIN_1))
				.andExpect(jsonPath("$.deleted").value(true))
				.andExpect(jsonPath("$.deletedAt").isNotEmpty());
	}

	@Test
	void deletingAVehicleTwiceSucceedsAndKeepsTheFirstDeletionTime() throws Exception {
		Vehicle vehicle = vehicles.save(TestData.vehicle(alice).build());

		mockMvc.perform(delete("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		String firstDeletedAt = JsonPath.read(mockMvc.perform(get("/api/vehicles/{id}", vehicle.getId())
				.header("Authorization", adminAuth)).andReturn().getResponse().getContentAsString(), "$.deletedAt");

		mockMvc.perform(delete("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.deletedAt").value(firstDeletedAt));
	}

	@Test
	void hidesTheVehiclesOfADeletedCustomerFromTheCustomerListAndTheVehicleList() throws Exception {
		Vehicle vehicle = vehicles.save(TestData.vehicle(alice).build());
		mockMvc.perform(delete("/api/customers/{id}", alice.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		mockMvc.perform(get("/api/vehicles").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(0));
		mockMvc.perform(get("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.deleted").value(true));
	}

	// paging

	@Test
	void pagesTheVehicleList() throws Exception {
		for (int i = 1; i <= 3; i++) {
			vehicles.save(TestData.vehicle(alice).vin("JTDKN3DU0A000000" + i).licensePlate("PAGE-" + i).build());
		}

		mockMvc.perform(get("/api/vehicles?size=2&sort=licensePlate").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(2))
				.andExpect(jsonPath("$.totalElements").value(3))
				.andExpect(jsonPath("$.totalPages").value(2))
				.andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[0].licensePlate").value("PAGE-1"))
				.andExpect(jsonPath("$.content[1].licensePlate").value("PAGE-2"));
		mockMvc.perform(get("/api/vehicles?size=2&page=1&sort=licensePlate,desc").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.page").value(1))
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.content[0].licensePlate").value("PAGE-1"));
	}

	@Test
	void usesTheDefaultPageSizeAndCapsAnOversizedOne() throws Exception {
		mockMvc.perform(get("/api/vehicles").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.size").value(20));
		mockMvc.perform(get("/api/vehicles?size=500").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.size").value(100));
	}

	@Test
	void rejectsInvalidPagingSortAndFilterParameters() throws Exception {
		mockMvc.perform(get("/api/vehicles?page=-1").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("page"));
		mockMvc.perform(get("/api/vehicles?size=0").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("size"));
		mockMvc.perform(get("/api/vehicles?sort=deleted").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("sort"));
		mockMvc.perform(get("/api/vehicles?customerId=abc").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest());
	}

	// access control

	static Stream<Arguments> endpoints() {
		String vehicle = "{\"customerId\":1,\"make\":\"Toyota\",\"model\":\"Corolla\",\"vin\":\"" + VIN_1
				+ "\",\"licensePlate\":\"ABC-1\",\"mileage\":1}";
		return Stream.of(
				Arguments.of(HttpMethod.POST, "/api/vehicles", vehicle),
				Arguments.of(HttpMethod.GET, "/api/vehicles", null),
				Arguments.of(HttpMethod.GET, "/api/vehicles/1", null),
				Arguments.of(HttpMethod.PUT, "/api/vehicles/1", vehicle),
				Arguments.of(HttpMethod.DELETE, "/api/vehicles/1", null));
	}

	static Stream<Arguments> writeEndpoints() {
		return endpoints().filter(arguments -> arguments.get()[0] != HttpMethod.GET);
	}

	@ParameterizedTest(name = "{0} {1} without a token is 401")
	@MethodSource("endpoints")
	void answers401WithoutAToken(HttpMethod method, String path, String body) throws Exception {
		mockMvc.perform(request(method, path, body))
				.andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "unauthenticated"));
	}

	@ParameterizedTest(name = "{0} {1} as a mechanic is 403")
	@MethodSource("endpoints")
	void answers403ForAMechanic(HttpMethod method, String path, String body) throws Exception {
		Employee mechanic = employees.save(TestData.employee().fullName("Mario Mechanic").build());
		accounts.save(UserAccount.forEmployee("mario", passwordEncoder.encode(PASSWORD), mechanic));

		mockMvc.perform(request(method, path, body).header("Authorization", bearer("mario")))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	@ParameterizedTest(name = "{0} {1} as a customer is 403")
	@MethodSource("writeEndpoints")
	void answers403ForACustomerOnEveryWrite(HttpMethod method, String path, String body) throws Exception {
		createLogin(alice, "alice");

		mockMvc.perform(request(method, path, body).header("Authorization", bearer("alice")))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	@Test
	void doesNotLetACustomerChangeTheirOwnVehicle() throws Exception {
		createLogin(alice, "alice");
		Vehicle mine = vehicles.save(TestData.vehicle(alice).build());

		mockMvc.perform(put("/api/vehicles/{id}", mine.getId()).header("Authorization", bearer("alice"))
						.contentType(MediaType.APPLICATION_JSON).content(vehicle(bob.getId(), VIN_1, "ABC-1234")))
				.andExpect(status().isForbidden());
		mockMvc.perform(delete("/api/vehicles/{id}", mine.getId()).header("Authorization", bearer("alice")))
				.andExpect(status().isForbidden());

		assertThat(vehicles.findById(mine.getId())).hasValueSatisfying(found -> {
			assertThat(found.getCustomer().getId()).isEqualTo(alice.getId());
			assertThat(found.isDeleted()).isFalse();
		});
	}

	// helpers

	private ResultActions postWithYear(int year, String vin) throws Exception {
		Map<String, Object> fields = vehicleFields(alice.getId(), vin, "ABC-1");
		fields.put("modelYear", year);
		return mockMvc.perform(post("/api/vehicles").header("Authorization", adminAuth)
				.contentType(MediaType.APPLICATION_JSON).content(body(fields)));
	}

	private void createLogin(Customer customer, String username) {
		accounts.save(UserAccount.forCustomer(username, passwordEncoder.encode(PASSWORD), customer.getId()));
	}

	private ResultActions login(String username, String password) throws Exception {
		return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"));
	}

	private String bearer(String username) throws Exception {
		MvcResult result = login(username, PASSWORD).andReturn();
		assertThat(result.getResponse().getStatus()).isEqualTo(200);
		return "Bearer " + JsonPath.<String>read(result.getResponse().getContentAsString(), "$.accessToken");
	}

	private static MockHttpServletRequestBuilder request(HttpMethod method, String path, String body) {
		MockHttpServletRequestBuilder builder = switch (method.name()) {
			case "POST" -> post(path);
			case "PUT" -> put(path);
			case "DELETE" -> delete(path);
			default -> get(path);
		};
		return body == null ? builder : builder.contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private String vehicle(Long customerId, String vin, String licensePlate) {
		return body(vehicleFields(customerId, vin, licensePlate));
	}

	private static Map<String, Object> vehicleFields(Long customerId, String vin, String licensePlate) {
		Map<String, Object> fields = new LinkedHashMap<>();
		fields.put("customerId", customerId);
		fields.put("make", "Toyota");
		fields.put("model", "Corolla");
		fields.put("modelYear", 2018);
		fields.put("vin", vin);
		fields.put("licensePlate", licensePlate);
		fields.put("mileage", 85_000);
		fields.put("color", "Blue");
		return fields;
	}

	private String body(Map<String, Object> fields) {
		return json.writeValueAsString(fields);
	}

}
