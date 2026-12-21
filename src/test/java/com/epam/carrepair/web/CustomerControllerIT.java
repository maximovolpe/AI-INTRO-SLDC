package com.epam.carrepair.web;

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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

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
class CustomerControllerIT {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String URN_PREFIX = "urn:car-repair:problem:";

	@Autowired
	private MockMvc mockMvc;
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

	@BeforeEach
	void createAdministrator() throws Exception {
		admin = employees.save(TestData.employee().fullName("Ada Admin").role(Role.ADMIN).build());
		accounts.save(UserAccount.forEmployee("ada", passwordEncoder.encode(PASSWORD), admin));
		adminAuth = bearer("ada");
	}

	// CRUD

	@Test
	void createsReadsUpdatesAndDeletesACustomer() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/customers").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body("  Alice Example ", "+34 (600) 111-222", "Alice@Example.COM")))
				.andExpect(status().isCreated())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.fullName").value("Alice Example"))
				.andExpect(jsonPath("$.phone").value("+34600111222"))
				.andExpect(jsonPath("$.email").value("alice@example.com"))
				.andExpect(jsonPath("$.deleted").value(false))
				.andExpect(jsonPath("$.deletedAt").doesNotExist())
				.andExpect(jsonPath("$.createdAt").isNotEmpty())
				.andExpect(jsonPath("$.account").doesNotExist())
				.andReturn();
		int id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

		mockMvc.perform(get("/api/customers/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(id))
				.andExpect(jsonPath("$.phone").value("+34600111222"));

		mockMvc.perform(put("/api/customers/{id}", id).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body("Alice B.", "600 333 444", null)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.fullName").value("Alice B."))
				.andExpect(jsonPath("$.phone").value("600333444"))
				.andExpect(jsonPath("$.email").doesNotExist());

		mockMvc.perform(delete("/api/customers/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/api/customers/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.deleted").value(true));
	}

	@Test
	void treatsABlankEmailAsNone() throws Exception {
		mockMvc.perform(post("/api/customers").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body("Alice Example", "600111222", "")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.email").doesNotExist());
	}

	@Test
	void reportsAnUnknownCustomerAsNotFoundOnEveryEndpointThatTakesAnId() throws Exception {
		mockMvc.perform(get("/api/customers/{id}", 999999).header("Authorization", adminAuth))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
		mockMvc.perform(put("/api/customers/{id}", 999999).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body("A B", "600111222", null)))
				.andExpect(status().isNotFound());
		mockMvc.perform(delete("/api/customers/{id}", 999999).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());
		mockMvc.perform(post("/api/customers/{id}/account", 999999).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(accountBody("nobody", PASSWORD)))
				.andExpect(status().isNotFound());
		mockMvc.perform(put("/api/customers/{id}/account", 999999).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
				.andExpect(status().isNotFound());
	}

	// validation

	@Test
	void listsEachInvalidFieldOfACreateRequestOnceAsAProblem() throws Exception {
		mockMvc.perform(post("/api/customers").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body("   ", "12-ab", "not-an-email")))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors.length()").value(3))
				.andExpect(jsonPath("$.errors[0].field").value("email"))
				.andExpect(jsonPath("$.errors[0].message").value("must be a well-formed email address"))
				.andExpect(jsonPath("$.errors[1].field").value("fullName"))
				.andExpect(jsonPath("$.errors[2].field").value("phone"))
				.andExpect(jsonPath("$.errors[2].message").isNotEmpty());
		assertThat(customers.count()).isZero();
	}

	@Test
	void rejectsAMissingPhoneAndANameOrEmailThatIsTooLong() throws Exception {
		mockMvc.perform(post("/api/customers").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"fullName\":\"" + "N".repeat(201) + "\",\"email\":\"" + "e".repeat(250)
								+ "@example.com\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(3))
				.andExpect(jsonPath("$.errors[0].field").value("email"))
				.andExpect(jsonPath("$.errors[1].field").value("fullName"))
				.andExpect(jsonPath("$.errors[2].field").value("phone"));
	}

	@ParameterizedTest(name = "phone \"{0}\" is rejected")
	@MethodSource("malformedPhones")
	void rejectsMalformedPhoneNumbers(String phone) throws Exception {
		mockMvc.perform(post("/api/customers").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body("Alice Example", phone, null)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("phone"));
	}

	static Stream<String> malformedPhones() {
		return Stream.of("12345", "abc 123 4567", "++34600111222", "600-111-222-333-444-555", "600111222x", "+");
	}

	@ParameterizedTest(name = "phone \"{0}\" is accepted as {1}")
	@MethodSource("wellFormedPhones")
	void acceptsAndNormalisesWellFormedPhoneNumbers(String phone, String stored) throws Exception {
		mockMvc.perform(post("/api/customers").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body("Alice Example", phone, null)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.phone").value(stored));
	}

	static Stream<Arguments> wellFormedPhones() {
		return Stream.of(
				Arguments.of("+34 600 111 222", "+34600111222"),
				Arguments.of("(555) 123-4567", "5551234567"),
				Arguments.of("1234567", "1234567"),
				Arguments.of("+123456789012345", "+123456789012345"));
	}

	@Test
	void rejectsAnUpdateWithInvalidFields() throws Exception {
		Customer customer = customers.save(TestData.customer().build());

		mockMvc.perform(put("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body("", "nope", "a@b")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(3));
	}

	// soft delete

	@Test
	void hidesADeletedCustomerFromTheListButStillReturnsItById() throws Exception {
		Customer alice = customers.save(TestData.customer().fullName("Alice Example").build());
		Customer bob = customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());

		mockMvc.perform(delete("/api/customers/{id}", alice.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		mockMvc.perform(get("/api/customers").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(bob.getId()));
		mockMvc.perform(get("/api/customers/{id}", alice.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(alice.getId()))
				.andExpect(jsonPath("$.fullName").value("Alice Example"))
				.andExpect(jsonPath("$.deleted").value(true))
				.andExpect(jsonPath("$.deletedAt").isNotEmpty());
	}

	@Test
	void softDeletesTheVehiclesAndKeepsTheWorkOrdersReadable() throws Exception {
		Customer customer = customers.save(TestData.customer().build());
		Vehicle vehicle = vehicles.save(TestData.vehicle(customer).build());
		WorkOrder order = workOrders.save(TestData.workOrder(customer, vehicle, admin));
		Customer other = customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());
		Vehicle otherVehicle = vehicles.save(TestData.vehicle(other).vin("JTDKN3DU0A0000002").build());

		mockMvc.perform(delete("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		assertThat(vehicles.findById(vehicle.getId())).hasValueSatisfying(found -> {
			assertThat(found.isDeleted()).isTrue();
			assertThat(found.getDeletedAt()).isNotNull();
		});
		assertThat(vehicles.findById(otherVehicle.getId())).hasValueSatisfying(found ->
				assertThat(found.isDeleted()).isFalse());
		assertThat(workOrders.findById(order.getId())).hasValueSatisfying(found -> {
			assertThat(found.getCustomer().getId()).isEqualTo(customer.getId());
			assertThat(found.getVehicle().getId()).isEqualTo(vehicle.getId());
		});
	}

	@Test
	void deletingTwiceSucceedsAndKeepsTheFirstDeletionTime() throws Exception {
		Customer customer = customers.save(TestData.customer().build());

		mockMvc.perform(delete("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		String firstDeletedAt = JsonPath.read(mockMvc.perform(get("/api/customers/{id}", customer.getId())
				.header("Authorization", adminAuth)).andReturn().getResponse().getContentAsString(), "$.deletedAt");

		mockMvc.perform(delete("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.deletedAt").value(firstDeletedAt));
	}

	@Test
	void rejectsAnUpdateOfADeletedCustomerWithAConflict() throws Exception {
		Customer customer = customers.save(TestData.customer().build());
		mockMvc.perform(delete("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		mockMvc.perform(put("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body("Changed Name", "600999888", null)))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		mockMvc.perform(get("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.fullName").value("Alice Example"));
	}

	@Test
	void allowsCreatingAgainACustomerWithThePhoneAndEmailOfADeletedOne() throws Exception {
		Customer old = customers.save(TestData.customer().build());
		mockMvc.perform(delete("/api/customers/{id}", old.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		MvcResult created = mockMvc.perform(post("/api/customers").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body("Alice Example", "+34 600 111 222", "alice@example.com")))
				.andExpect(status().isCreated())
				.andReturn();

		int newId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
		assertThat((long) newId).isNotEqualTo(old.getId());
		mockMvc.perform(get("/api/customers").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(newId));
		mockMvc.perform(get("/api/customers/{id}", old.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.deleted").value(true));
	}

	// paging

	@Test
	void pagesTheCustomerList() throws Exception {
		for (int i = 1; i <= 3; i++) {
			customers.save(TestData.customer().fullName("Customer " + i).phone("+3460000000" + i).build());
		}

		mockMvc.perform(get("/api/customers?size=2&sort=fullName").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(2))
				.andExpect(jsonPath("$.totalElements").value(3))
				.andExpect(jsonPath("$.totalPages").value(2))
				.andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[0].fullName").value("Customer 1"))
				.andExpect(jsonPath("$.content[1].fullName").value("Customer 2"));
		mockMvc.perform(get("/api/customers?size=2&page=1&sort=fullName,desc").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(1))
				.andExpect(jsonPath("$.totalElements").value(3))
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.content[0].fullName").value("Customer 1"));
	}

	@Test
	void usesTheDefaultPageSizeAndCapsAnOversizedOne() throws Exception {
		mockMvc.perform(get("/api/customers").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.size").value(20));
		mockMvc.perform(get("/api/customers?size=500").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.size").value(100));
	}

	@Test
	void rejectsInvalidPagingAndSortParameters() throws Exception {
		mockMvc.perform(get("/api/customers?page=-1").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("page"));
		mockMvc.perform(get("/api/customers?size=0").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("size"));
		mockMvc.perform(get("/api/customers?sort=deleted").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("sort"));
	}

	@Test
	void showsTheLoginOfEachCustomerInTheList() throws Exception {
		Customer alice = customers.save(TestData.customer().fullName("Alice Example").build());
		customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());
		accounts.save(UserAccount.forCustomer("alice", passwordEncoder.encode(PASSWORD), alice.getId()));

		mockMvc.perform(get("/api/customers?sort=fullName").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].account.username").value("alice"))
				.andExpect(jsonPath("$.content[0].account.enabled").value(true))
				.andExpect(jsonPath("$.content[1].account").doesNotExist());
	}

	// logins

	@Test
	void createsALoginThatCanSignInAndSeesTheCustomerIdOnMe() throws Exception {
		Customer customer = customers.save(TestData.customer().build());

		MvcResult created = mockMvc.perform(post("/api/customers/{id}/account", customer.getId())
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON)
						.content(accountBody("alice", PASSWORD)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.username").value("alice"))
				.andExpect(jsonPath("$.enabled").value(true))
				.andReturn();

		String response = created.getResponse().getContentAsString();
		assertThat(response).doesNotContain(PASSWORD).doesNotContainIgnoringCase("hash").doesNotContain("$2a$");
		UserAccount stored = accounts.findByUsername("alice").orElseThrow();
		assertThat(stored.getRole()).isEqualTo(Role.CUSTOMER);
		assertThat(stored.getCustomerId()).isEqualTo(customer.getId());
		assertThat(passwordEncoder.matches(PASSWORD, stored.getPasswordHash())).isTrue();

		String customerAuth = bearer("alice");
		mockMvc.perform(get("/api/auth/me").header("Authorization", customerAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.role").value("CUSTOMER"))
				.andExpect(jsonPath("$.customerId").value(customer.getId()))
				.andExpect(jsonPath("$.employeeId").doesNotExist());
		mockMvc.perform(get("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.account.username").value("alice"));
	}

	@Test
	void refusesASecondLoginForTheSameCustomer() throws Exception {
		Customer customer = customers.save(TestData.customer().build());
		createLogin(customer, "alice");

		mockMvc.perform(post("/api/customers/{id}/account", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(accountBody("alice2", PASSWORD)))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		assertThat(accounts.existsByUsername("alice2")).isFalse();
	}

	@Test
	void refusesAUsernameThatAnotherLoginAlreadyUses() throws Exception {
		Customer customer = customers.save(TestData.customer().build());

		mockMvc.perform(post("/api/customers/{id}/account", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(accountBody("ada", PASSWORD)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("The username is already taken."));
	}

	@Test
	void keepsTheUsernameOfADeletedCustomerTakenBecauseItsLoginStaysAsHistory() throws Exception {
		Customer old = customers.save(TestData.customer().build());
		createLogin(old, "alice");
		mockMvc.perform(delete("/api/customers/{id}", old.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		Customer again = customers.save(TestData.customer().phone("+34600333444").build());

		mockMvc.perform(post("/api/customers/{id}/account", again.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(accountBody("alice", PASSWORD)))
				.andExpect(status().isConflict());
	}

	@Test
	void refusesALoginForADeletedCustomer() throws Exception {
		Customer customer = customers.save(TestData.customer().build());
		mockMvc.perform(delete("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		mockMvc.perform(post("/api/customers/{id}/account", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(accountBody("alice", PASSWORD)))
				.andExpect(status().isConflict());
		assertThat(accounts.existsByUsername("alice")).isFalse();
	}

	@Test
	void rejectsInvalidLoginFieldsAsValidationProblems() throws Exception {
		Customer customer = customers.save(TestData.customer().build());

		mockMvc.perform(post("/api/customers/{id}/account", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(accountBody("bad name", "1234567")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(2))
				.andExpect(jsonPath("$.errors[0].field").value("password"))
				.andExpect(jsonPath("$.errors[1].field").value("username"));
		mockMvc.perform(post("/api/customers/{id}/account", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(accountBody("alice", "p".repeat(73))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("password"));
		mockMvc.perform(put("/api/customers/{id}/account", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("enabled"));
		assertThat(accounts.existsByCustomerId(customer.getId())).isFalse();
	}

	@Test
	void disablingTheLoginMakesTheNextLoginFailAndReEnablingRestoresIt() throws Exception {
		Customer customer = customers.save(TestData.customer().build());
		createLogin(customer, "alice");
		login("alice", PASSWORD).andExpect(status().isOk());

		mockMvc.perform(put("/api/customers/{id}/account", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.enabled").value(false))
				.andExpect(jsonPath("$.username").value("alice"));
		login("alice", PASSWORD).andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

		mockMvc.perform(put("/api/customers/{id}/account", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.enabled").value(true));
		login("alice", PASSWORD).andExpect(status().isOk());
	}

	@Test
	void reportsACustomerWithoutALoginAsNotFoundWhenTheLoginIsToggled() throws Exception {
		Customer customer = customers.save(TestData.customer().build());

		mockMvc.perform(put("/api/customers/{id}/account", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
				.andExpect(status().isNotFound());
	}

	@Test
	void deletingTheCustomerDisablesTheLoginAndRefusesToEnableItAgain() throws Exception {
		Customer customer = customers.save(TestData.customer().build());
		createLogin(customer, "alice");
		login("alice", PASSWORD).andExpect(status().isOk());

		mockMvc.perform(delete("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		login("alice", PASSWORD).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.deleted").value(true))
				.andExpect(jsonPath("$.account.enabled").value(false));
		mockMvc.perform(put("/api/customers/{id}/account", customer.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
				.andExpect(status().isConflict());
		login("alice", PASSWORD).andExpect(status().isUnauthorized());
	}

	@Test
	void keepsATokenThatWasIssuedBeforeTheCustomerWasDeletedUntilItExpires() throws Exception {
		Customer customer = customers.save(TestData.customer().build());
		createLogin(customer, "alice");
		String customerAuth = bearer("alice");

		mockMvc.perform(delete("/api/customers/{id}", customer.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		// Tokens are checked from their claims only (Increment 11), so the token lives on until it expires.
		mockMvc.perform(get("/api/auth/me").header("Authorization", customerAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customerId").value(customer.getId()));
	}

	// access control

	static Stream<Arguments> endpoints() {
		String customer = "{\"fullName\":\"Greta Gears\",\"phone\":\"600111222\"}";
		String account = "{\"username\":\"greta\",\"password\":\"Correct-Horse-9\"}";
		return Stream.of(
				Arguments.of(HttpMethod.POST, "/api/customers", customer),
				Arguments.of(HttpMethod.GET, "/api/customers", null),
				Arguments.of(HttpMethod.GET, "/api/customers/1", null),
				Arguments.of(HttpMethod.PUT, "/api/customers/1", customer),
				Arguments.of(HttpMethod.DELETE, "/api/customers/1", null),
				Arguments.of(HttpMethod.POST, "/api/customers/1/account", account),
				Arguments.of(HttpMethod.PUT, "/api/customers/1/account", "{\"enabled\":true}"));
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
	@MethodSource("endpoints")
	void answers403ForACustomer(HttpMethod method, String path, String body) throws Exception {
		Customer customer = customers.save(TestData.customer().build());
		createLogin(customer, "alice");

		mockMvc.perform(request(method, path, body).header("Authorization", bearer("alice")))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	// helpers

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

	private static String body(String fullName, String phone, String email) {
		return "{\"fullName\":\"" + fullName + "\",\"phone\":\"" + phone + "\""
				+ (email == null ? "" : ",\"email\":\"" + email + "\"") + "}";
	}

	private static String accountBody(String username, String password) {
		return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
	}

}
