package com.epam.carrepair.web;

import java.math.BigDecimal;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.LineItem;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.RepairServiceRepository;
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

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EmployeeControllerIT {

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
	@Autowired
	private RepairServiceRepository repairServices;
	@Autowired
	private LineItemRepository lineItems;
	@Autowired
	private PaymentRepository payments;

	private Employee admin;
	private Employee mechanic;
	private String adminAuth;

	@BeforeEach
	void createStaff() throws Exception {
		admin = employees.save(TestData.employee().fullName("Ada Admin").role(Role.ADMIN).build());
		mechanic = employees.save(TestData.employee().fullName("Mario Mechanic").build());
		createLogin("ada", admin);
		createLogin("mario", mechanic);
		adminAuth = bearer("ada");
	}

	// CRUD

	@Test
	void createsReadsUpdatesAndDeletesAnEmployee() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/employees").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(createBody("  Greta Gears ", "MECHANIC", "41.5", "Gearboxes", null)))
				.andExpect(status().isCreated())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.fullName").value("Greta Gears"))
				.andExpect(jsonPath("$.role").value("MECHANIC"))
				.andExpect(jsonPath("$.hourlyRate").value(41.5))
				.andExpect(jsonPath("$.specialization").value("Gearboxes"))
				.andExpect(jsonPath("$.active").value(true))
				.andExpect(jsonPath("$.account").doesNotExist())
				.andReturn();
		int id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

		mockMvc.perform(get("/api/employees/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(id))
				.andExpect(jsonPath("$.fullName").value("Greta Gears"));

		mockMvc.perform(put("/api/employees/{id}", id).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(updateBody("Greta G.", "MECHANIC", "45.00", null, true)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.fullName").value("Greta G."))
				.andExpect(jsonPath("$.hourlyRate").value(45.0))
				.andExpect(jsonPath("$.specialization").doesNotExist());

		mockMvc.perform(delete("/api/employees/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/api/employees/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
	}

	@Test
	void createsAnEmployeeWithALoginThatCanSignInAndNeverReturnsTheSecret() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/employees").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(createBody("Greta Gears", "MECHANIC", "41.50", null,
								"{\"username\":\"greta\",\"password\":\"" + PASSWORD + "\"}")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.account.username").value("greta"))
				.andExpect(jsonPath("$.account.role").value("MECHANIC"))
				.andExpect(jsonPath("$.account.enabled").value(true))
				.andReturn();

		String body = created.getResponse().getContentAsString();
		assertThat(body).doesNotContain(PASSWORD).doesNotContainIgnoringCase("hash").doesNotContain("$2a$");
		UserAccount stored = accounts.findByUsername("greta").orElseThrow();
		assertThat(stored.getPasswordHash()).matches("\\$2[aby]\\$\\d{2}\\$.{53}");
		assertThat(passwordEncoder.matches(PASSWORD, stored.getPasswordHash())).isTrue();
		login("greta", PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("MECHANIC"));
	}

	@Test
	void returnsTheEmployeeTogetherWithItsLoginOnGet() throws Exception {
		mockMvc.perform(get("/api/employees/{id}", mechanic.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.account.username").value("mario"))
				.andExpect(jsonPath("$.account.enabled").value(true));
	}

	@Test
	void reportsAnUnknownEmployeeAsNotFoundOnEveryEndpointThatTakesAnId() throws Exception {
		mockMvc.perform(put("/api/employees/{id}", 999999).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(updateBody("X Y", "MECHANIC", "1", null, true)))
				.andExpect(status().isNotFound());
		mockMvc.perform(delete("/api/employees/{id}", 999999).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());
		mockMvc.perform(post("/api/employees/{id}/account", 999999).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"nobody\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isNotFound());
		mockMvc.perform(put("/api/employees/{id}/account", 999999).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
				.andExpect(status().isNotFound());
	}

	// validation

	@Test
	void listsEachInvalidFieldOfACreateRequestOnceAsAProblem() throws Exception {
		mockMvc.perform(post("/api/employees").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(createBody("   ", "MECHANIC", "-1", null,
								"{\"username\":\"greta\",\"password\":\"short\"}")))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors.length()").value(3))
				.andExpect(jsonPath("$.errors[0].field").value("account.password"))
				.andExpect(jsonPath("$.errors[0].message").isNotEmpty())
				.andExpect(jsonPath("$.errors[1].field").value("fullName"))
				.andExpect(jsonPath("$.errors[2].field").value("hourlyRate"));
		assertThat(accounts.existsByUsername("greta")).isFalse();
	}

	@Test
	void rejectsTheCustomerRoleAndAMissingRateAsValidationProblems() throws Exception {
		mockMvc.perform(post("/api/employees").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"fullName\":\"Greta Gears\",\"role\":\"CUSTOMER\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(2))
				.andExpect(jsonPath("$.errors[0].field").value("hourlyRate"))
				.andExpect(jsonPath("$.errors[1].field").value("role"))
				.andExpect(jsonPath("$.errors[1].message").value("must be ADMIN or MECHANIC"));
	}

	@Test
	void rejectsAnUnknownRoleAsAMalformedRequest() throws Exception {
		mockMvc.perform(post("/api/employees").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(createBody("Greta Gears", "BOSS", "10", null, null)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "malformed-request"));
	}

	@Test
	void rejectsUnsupportedUsernamesAndOversizedFields() throws Exception {
		mockMvc.perform(post("/api/employees").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(createBody("G".repeat(201), "MECHANIC", "10.001", "S".repeat(201),
								"{\"username\":\"bad name\",\"password\":\"" + "p".repeat(73) + "\"}")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(5))
				.andExpect(jsonPath("$.errors[0].field").value("account.password"))
				.andExpect(jsonPath("$.errors[1].field").value("account.username"))
				.andExpect(jsonPath("$.errors[2].field").value("fullName"))
				.andExpect(jsonPath("$.errors[3].field").value("hourlyRate"))
				.andExpect(jsonPath("$.errors[4].field").value("specialization"));
	}

	@Test
	void rejectsAnUpdateWithoutTheActiveFlagOrWithANegativeRate() throws Exception {
		mockMvc.perform(put("/api/employees/{id}", mechanic.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"fullName\":\"Mario\",\"role\":\"MECHANIC\",\"hourlyRate\":-5}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(2))
				.andExpect(jsonPath("$.errors[0].field").value("active"))
				.andExpect(jsonPath("$.errors[1].field").value("hourlyRate"));
	}

	@Test
	void rejectsAShortPasswordOnTheLoginEndpointOfAnEmployee() throws Exception {
		Employee bare = employees.save(TestData.employee().fullName("Bare Employee").build());

		mockMvc.perform(post("/api/employees/{id}/account", bare.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"bare\",\"password\":\"1234567\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("password"));
	}

	@Test
	void rejectsADuplicateUsernameWithAConflictProblem() throws Exception {
		mockMvc.perform(post("/api/employees").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(createBody("Another Mario", "MECHANIC", "10", null,
								"{\"username\":\"mario\",\"password\":\"" + PASSWORD + "\"}")))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"))
				.andExpect(jsonPath("$.detail").value("The username is already taken."));
		assertThat(employees.findAll()).noneMatch(employee -> "Another Mario".equals(employee.getFullName()));
	}

	// paging and filters

	@Test
	void pagesTheEmployeeList() throws Exception {
		for (int i = 1; i <= 3; i++) {
			employees.save(TestData.employee().fullName("Retired " + i).active(false).build());
		}

		mockMvc.perform(get("/api/employees?role=MECHANIC&active=false&size=2&sort=fullName").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(2))
				.andExpect(jsonPath("$.totalElements").value(3))
				.andExpect(jsonPath("$.totalPages").value(2))
				.andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[0].fullName").value("Retired 1"))
				.andExpect(jsonPath("$.content[1].fullName").value("Retired 2"));
		mockMvc.perform(get("/api/employees?role=MECHANIC&active=false&size=2&page=1&sort=fullName,desc")
						.header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(1))
				.andExpect(jsonPath("$.totalElements").value(3))
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.content[0].fullName").value("Retired 1"));
	}

	@Test
	void filtersTheListByRoleAndShowsTheLoginOfEachEmployee() throws Exception {
		mockMvc.perform(get("/api/employees?role=ADMIN&active=true").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].fullName").value("Ada Admin"))
				.andExpect(jsonPath("$.content[0].account.username").value("ada"));
	}

	@Test
	void usesTheDefaultPageSizeAndCapsAnOversizedOne() throws Exception {
		mockMvc.perform(get("/api/employees").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.size").value(20));
		mockMvc.perform(get("/api/employees?size=500").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.size").value(100));
	}

	@Test
	void rejectsInvalidPagingSortAndFilterParameters() throws Exception {
		mockMvc.perform(get("/api/employees?page=-1").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("page"));
		mockMvc.perform(get("/api/employees?size=0").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("size"));
		mockMvc.perform(get("/api/employees?sort=passwordHash").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("sort"));
		mockMvc.perform(get("/api/employees?role=BOSS").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest());
	}

	// logins

	@Test
	void disablingAMechanicsLoginMakesTheNextLoginFailAndReEnablingRestoresIt() throws Exception {
		login("mario", PASSWORD).andExpect(status().isOk());

		mockMvc.perform(put("/api/employees/{id}/account", mechanic.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.enabled").value(false))
				.andExpect(jsonPath("$.username").value("mario"));
		login("mario", PASSWORD).andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

		mockMvc.perform(put("/api/employees/{id}/account", mechanic.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.enabled").value(true));
		login("mario", PASSWORD).andExpect(status().isOk());
	}

	@Test
	void deactivatingAnEmployeeDisablesTheLoginAndRefusesToEnableItAgainUntilReactivated() throws Exception {
		mockMvc.perform(put("/api/employees/{id}", mechanic.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(updateBody("Mario Mechanic", "MECHANIC", "32.50", "Engines", false)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(false))
				.andExpect(jsonPath("$.account.enabled").value(false));
		login("mario", PASSWORD).andExpect(status().isUnauthorized());

		mockMvc.perform(put("/api/employees/{id}/account", mechanic.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
				.andExpect(status().isConflict());
		mockMvc.perform(put("/api/employees/{id}", mechanic.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(updateBody("Mario Mechanic", "MECHANIC", "32.50", "Engines", true)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.account.enabled").value(false));
		mockMvc.perform(put("/api/employees/{id}/account", mechanic.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
				.andExpect(status().isOk());
		login("mario", PASSWORD).andExpect(status().isOk());
	}

	@Test
	void keepsATokenThatWasIssuedBeforeTheLoginWasDisabledUntilItExpires() throws Exception {
		String marioAuth = bearer("mario");

		mockMvc.perform(put("/api/employees/{id}/account", mechanic.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
				.andExpect(status().isOk());

		mockMvc.perform(get("/api/auth/me").header("Authorization", marioAuth)).andExpect(status().isOk());
	}

	@Test
	void createsALoginLaterForAnEmployeeThatHasNoneAndRefusesASecondOne() throws Exception {
		Employee bare = employees.save(TestData.employee().fullName("Bare Employee").build());

		mockMvc.perform(post("/api/employees/{id}/account", bare.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"bare\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.username").value("bare"))
				.andExpect(jsonPath("$.role").value("MECHANIC"))
				.andExpect(jsonPath("$.enabled").value(true));
		login("bare", PASSWORD).andExpect(status().isOk());

		mockMvc.perform(post("/api/employees/{id}/account", bare.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"bare2\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isConflict());
	}

	@Test
	void reportsALoginRequestForAnEmployeeWithoutALoginAsNotFound() throws Exception {
		Employee bare = employees.save(TestData.employee().fullName("Bare Employee").build());

		mockMvc.perform(put("/api/employees/{id}/account", bare.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
				.andExpect(status().isNotFound());
	}

	@Test
	void rejectsALoginStatusRequestWithoutTheEnabledFlag() throws Exception {
		mockMvc.perform(put("/api/employees/{id}/account", mechanic.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("enabled"));
	}

	@Test
	void changingTheRoleOfAnEmployeeChangesTheRoleOfItsLoginForNewTokens() throws Exception {
		mockMvc.perform(put("/api/employees/{id}", mechanic.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(updateBody("Mario Mechanic", "ADMIN", "32.50", null, true)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.role").value("ADMIN"))
				.andExpect(jsonPath("$.account.role").value("ADMIN"));

		login("mario", PASSWORD).andExpect(jsonPath("$.role").value("ADMIN"));
	}

	// last administrator

	@Test
	void refusesToRemoveTheLastEnabledAdministratorInEveryWay() throws Exception {
		mockMvc.perform(put("/api/employees/{id}", admin.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(updateBody("Ada Admin", "ADMIN", "32.50", null, false)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"))
				.andExpect(result -> assertThat(result.getResponse().getContentAsString())
						.contains("last enabled administrator"));
		mockMvc.perform(put("/api/employees/{id}", admin.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(updateBody("Ada Admin", "MECHANIC", "32.50", null, true)))
				.andExpect(status().isConflict());
		mockMvc.perform(put("/api/employees/{id}/account", admin.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
				.andExpect(status().isConflict());
		mockMvc.perform(delete("/api/employees/{id}", admin.getId()).header("Authorization", adminAuth))
				.andExpect(status().isConflict());

		login("ada", PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
		assertThat(employees.findById(admin.getId())).hasValueSatisfying(employee -> {
			assertThat(employee.isActive()).isTrue();
			assertThat(employee.getRole()).isEqualTo(Role.ADMIN);
		});
	}

	@Test
	void letsAnAdministratorBeRemovedOnceAnotherEnabledOneExists() throws Exception {
		mockMvc.perform(post("/api/employees").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(createBody("Bob Boss", "ADMIN", "0", null,
								"{\"username\":\"bob\",\"password\":\"" + PASSWORD + "\"}")))
				.andExpect(status().isCreated());

		mockMvc.perform(put("/api/employees/{id}", admin.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(updateBody("Ada Admin", "ADMIN", "0", null, false)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.account.enabled").value(false));

		// Bob is now the only enabled administrator and is protected like Ada was.
		Long bobId = accounts.findByUsername("bob").orElseThrow().getEmployee().getId();
		mockMvc.perform(delete("/api/employees/{id}", bobId).header("Authorization", bearer("bob")))
				.andExpect(status().isConflict());
		assertThat(employees.existsById(bobId)).isTrue();
	}

	// delete

	@Test
	void refusesToDeleteAnEmployeeThatIsTheAdvisorOfAnOrder() throws Exception {
		order(admin, null);

		mockMvc.perform(delete("/api/employees/{id}", admin.getId()).header("Authorization", bearerOfSecondAdmin()))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
		assertThat(employees.existsById(admin.getId())).isTrue();
		assertThat(accounts.existsByEmployeeId(admin.getId())).isTrue();
	}

	@Test
	void refusesToDeleteAnEmployeeThatIsTheMechanicOfAnOrder() throws Exception {
		order(admin, mechanic);

		mockMvc.perform(delete("/api/employees/{id}", mechanic.getId()).header("Authorization", adminAuth))
				.andExpect(status().isConflict());
		assertThat(employees.existsById(mechanic.getId())).isTrue();
		assertThat(accounts.existsByEmployeeId(mechanic.getId())).isTrue();
	}

	@Test
	void refusesToDeleteAnEmployeeThatPerformedALine() throws Exception {
		WorkOrder order = order(admin, null);
		RepairService service = repairServices.save(TestData.repairService().build());
		lineItems.save(LineItem.forService(order, service, BigDecimal.ONE, new BigDecimal("49.90"), mechanic,
				TestData.NOW));

		mockMvc.perform(delete("/api/employees/{id}", mechanic.getId()).header("Authorization", adminAuth))
				.andExpect(status().isConflict());
		assertThat(employees.existsById(mechanic.getId())).isTrue();
	}

	@Test
	void refusesToDeleteAnEmployeeWhoseLoginRecordedAPayment() throws Exception {
		WorkOrder order = order(admin, null);
		payments.save(TestData.payment(order, "10.00", accounts.findByUsername("mario").orElseThrow()));

		mockMvc.perform(delete("/api/employees/{id}", mechanic.getId()).header("Authorization", adminAuth))
				.andExpect(status().isConflict());
		assertThat(accounts.existsByUsername("mario")).isTrue();
		assertThat(employees.existsById(mechanic.getId())).isTrue();
	}

	@Test
	void deletesAnUnreferencedEmployeeTogetherWithItsLogin() throws Exception {
		mockMvc.perform(delete("/api/employees/{id}", mechanic.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		assertThat(employees.existsById(mechanic.getId())).isFalse();
		assertThat(accounts.existsByUsername("mario")).isFalse();
		login("mario", PASSWORD).andExpect(status().isUnauthorized());
	}

	// access control

	static Stream<Arguments> endpoints() {
		String employee = "{\"fullName\":\"Greta Gears\",\"role\":\"MECHANIC\",\"hourlyRate\":10}";
		String update = "{\"fullName\":\"Greta Gears\",\"role\":\"MECHANIC\",\"hourlyRate\":10,\"active\":true}";
		String account = "{\"username\":\"greta\",\"password\":\"Correct-Horse-9\"}";
		return Stream.of(
				Arguments.of(HttpMethod.POST, "/api/employees", employee),
				Arguments.of(HttpMethod.GET, "/api/employees", null),
				Arguments.of(HttpMethod.GET, "/api/employees/1", null),
				Arguments.of(HttpMethod.PUT, "/api/employees/1", update),
				Arguments.of(HttpMethod.DELETE, "/api/employees/1", null),
				Arguments.of(HttpMethod.POST, "/api/employees/1/account", account),
				Arguments.of(HttpMethod.PUT, "/api/employees/1/account", "{\"enabled\":true}"));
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
		mockMvc.perform(request(method, path, body).header("Authorization", bearer("mario")))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	@ParameterizedTest(name = "{0} {1} as a customer is 403")
	@MethodSource("endpoints")
	void answers403ForACustomer(HttpMethod method, String path, String body) throws Exception {
		Customer customer = customers.save(TestData.customer().build());
		accounts.save(UserAccount.forCustomer("alice", passwordEncoder.encode(PASSWORD), customer.getId()));

		mockMvc.perform(request(method, path, body).header("Authorization", bearer("alice")))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	// helpers

	private WorkOrder order(Employee advisor, Employee assignedMechanic) {
		Customer customer = customers.save(TestData.customer().build());
		Vehicle vehicle = vehicles.save(TestData.vehicle(customer).build());
		WorkOrder order = TestData.workOrder(customer, vehicle, advisor);
		order.setMechanic(assignedMechanic);
		return workOrders.save(order);
	}

	/** A second enabled administrator, so the request that deletes {@code admin} is judged on references only. */
	private String bearerOfSecondAdmin() throws Exception {
		Employee second = employees.save(TestData.employee().fullName("Second Admin").role(Role.ADMIN).build());
		createLogin("second", second);
		return bearer("second");
	}

	private void createLogin(String username, Employee employee) {
		accounts.save(UserAccount.forEmployee(username, passwordEncoder.encode(PASSWORD), employee));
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

	private static String createBody(String fullName, String role, String hourlyRate, String specialization,
			String account) {
		return "{\"fullName\":\"" + fullName + "\",\"role\":\"" + role + "\",\"hourlyRate\":" + hourlyRate
				+ (specialization == null ? "" : ",\"specialization\":\"" + specialization + "\"")
				+ (account == null ? "" : ",\"account\":" + account) + "}";
	}

	private static String updateBody(String fullName, String role, String hourlyRate, String specialization,
			boolean active) {
		return "{\"fullName\":\"" + fullName + "\",\"role\":\"" + role + "\",\"hourlyRate\":" + hourlyRate
				+ (specialization == null ? "" : ",\"specialization\":\"" + specialization + "\"")
				+ ",\"active\":" + active + "}";
	}

}
