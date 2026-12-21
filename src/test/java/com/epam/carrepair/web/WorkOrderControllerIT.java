package com.epam.carrepair.web;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.security.AccountUserDetails;
import com.epam.carrepair.security.JwtService;
import com.epam.carrepair.support.TestData;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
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
 * Work order create, read and update through the real filter chain, method security and the access policy. Tokens come
 * from {@link JwtService} for accounts that exist only as claims (the employees and customers they point at are real
 * rows), and every row is created inside the test transaction and rolled back, so no login is left behind for
 * {@code AdminBootstrapRunnerIT}. The test and the requests share one persistence context, so state that a test
 * changes directly goes through the repositories, not through SQL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class WorkOrderControllerIT {

	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String VIN_1 = "JTDKN3DU0A0000001";
	private static final String VIN_2 = "WVWZZZ1JZ3W386752";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JsonMapper json;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private WorkOrderRepository orders;

	private Employee adminEmployee;
	private Employee mario;
	private Employee olga;
	private Customer alice;
	private Customer bob;
	private Vehicle alicesCar;
	private Vehicle bobsCar;

	private String adminAuth;
	private String marioAuth;
	private String olgaAuth;
	private String aliceAuth;
	private String bobAuth;

	@BeforeEach
	void seedPeopleAndTokens() {
		adminEmployee = employees.save(TestData.employee().fullName("Ada Admin").role(Role.ADMIN).build());
		mario = employees.save(TestData.employee().fullName("Mario Mechanic").build());
		olga = employees.save(TestData.employee().fullName("Olga Other").build());
		alice = customers.save(TestData.customer().fullName("Alice Example").phone("+34600111222").build());
		bob = customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());
		alicesCar = vehicles.save(TestData.vehicle(alice).vin(VIN_1).licensePlate("ABC-1234").build());
		bobsCar = vehicles.save(TestData.vehicle(bob).vin(VIN_2).licensePlate("XYZ-9876").build());

		adminAuth = token("ada", Role.ADMIN, adminEmployee.getId(), null);
		marioAuth = token("mario", Role.MECHANIC, mario.getId(), null);
		olgaAuth = token("olga", Role.MECHANIC, olga.getId(), null);
		aliceAuth = token("alice", Role.CUSTOMER, null, alice.getId());
		bobAuth = token("bob", Role.CUSTOMER, null, bob.getId());
	}

	// create and read as ADMIN

	@Test
	void letsAnAdminCreateAnAppointmentAndReadItBack() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/work-orders").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(create(alice, alicesCar, "  Squeaking brakes ", mario.getId()))))
				.andExpect(status().isCreated())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.status").value("APPOINTMENT"))
				.andExpect(jsonPath("$.complaint").value("Squeaking brakes"))
				.andExpect(jsonPath("$.customer.id").value(alice.getId()))
				.andExpect(jsonPath("$.customer.fullName").value("Alice Example"))
				.andExpect(jsonPath("$.customer.deleted").value(false))
				.andExpect(jsonPath("$.vehicle.id").value(alicesCar.getId()))
				.andExpect(jsonPath("$.vehicle.make").value("Toyota"))
				.andExpect(jsonPath("$.vehicle.model").value("Corolla"))
				.andExpect(jsonPath("$.vehicle.vin").value(VIN_1))
				.andExpect(jsonPath("$.vehicle.licensePlate").value("ABC-1234"))
				.andExpect(jsonPath("$.advisor.id").value(adminEmployee.getId()))
				.andExpect(jsonPath("$.advisor.fullName").value("Ada Admin"))
				.andExpect(jsonPath("$.mechanic.id").value(mario.getId()))
				.andExpect(jsonPath("$.mechanic.fullName").value("Mario Mechanic"))
				.andReturn();
		String createdBody = created.getResponse().getContentAsString();
		long id = ((Number) JsonPath.read(createdBody, "$.id")).longValue();
		assertThat(createdBody).contains("\"total\":0.00");
		assertThat(json.readTree(createdBody).get("intakeDate").asString()).isNotBlank();

		mockMvc.perform(get("/api/work-orders/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(id))
				.andExpect(jsonPath("$.status").value("APPOINTMENT"))
				.andExpect(jsonPath("$.customer.fullName").value("Alice Example"))
				.andExpect(jsonPath("$.mechanic.fullName").value("Mario Mechanic"));

		WorkOrder stored = orders.findById(id).orElseThrow();
		assertThat(stored.getStatus()).isEqualTo(WorkOrderStatus.APPOINTMENT);
		assertThat(stored.getTotal()).isEqualTo(new java.math.BigDecimal("0.00"));
		assertThat(stored.getAdvisor().getId()).isEqualTo(adminEmployee.getId());
		assertThat(jdbc.queryForObject("select customer_id from work_order where id = ?", Long.class, id))
				.isEqualTo(alice.getId());
	}

	@Test
	void createsAnOrderFromTheRequiredFieldsAloneAndHonoursAnExplicitIntakeDate() throws Exception {
		Map<String, Object> fields = new LinkedHashMap<>();
		fields.put("customerId", alice.getId());
		fields.put("vehicleId", alicesCar.getId());
		fields.put("intakeDate", "2027-01-05T08:00:00Z");

		MvcResult created = mockMvc.perform(post("/api/work-orders").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(fields)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("APPOINTMENT"))
				.andReturn();

		JsonNode created1 = json.readTree(created.getResponse().getContentAsString());
		assertThat(Instant.parse(created1.get("intakeDate").asString())).isEqualTo(Instant.parse("2027-01-05T08:00:00Z"));
		assertThat(created1.path("complaint").isNull() || created1.path("complaint").isMissingNode()).isTrue();
		assertThat(created1.path("mechanic").isNull() || created1.path("mechanic").isMissingNode()).isTrue();
	}

	@Test
	void reportsAnUnknownOrderAsNotFoundForAnAdminOnGetAndPut() throws Exception {
		mockMvc.perform(get("/api/work-orders/{id}", 999999).header("Authorization", adminAuth))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
		mockMvc.perform(put("/api/work-orders/{id}", 999999).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"complaint\":\"x\"}"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
	}

	// validation and business conflicts on create

	@Test
	void listsEachInvalidFieldOfACreateRequestOnceAsAProblem() throws Exception {
		Map<String, Object> invalid = new LinkedHashMap<>();
		invalid.put("complaint", "x".repeat(2001));
		invalid.put("mechanicId", 0);

		mockMvc.perform(post("/api/work-orders").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(invalid)))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors.length()").value(4))
				.andExpect(jsonPath("$.errors[0].field").value("complaint"))
				.andExpect(jsonPath("$.errors[1].field").value("customerId"))
				.andExpect(jsonPath("$.errors[2].field").value("mechanicId"))
				.andExpect(jsonPath("$.errors[3].field").value("vehicleId"));
		assertThat(orders.count()).isZero();
	}

	@Test
	void rejectsAMalformedBodyAnEmptyBodyAndAnIntakeDateThatIsNotAnInstant() throws Exception {
		for (String bad : new String[] {"{not json", "",
				"{\"customerId\":1,\"vehicleId\":1,\"intakeDate\":\"yesterday\"}"}) {
			mockMvc.perform(post("/api/work-orders").header("Authorization", adminAuth)
							.contentType(MediaType.APPLICATION_JSON).content(bad))
					.andExpect(status().isBadRequest())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "malformed-request"));
		}
		assertThat(orders.count()).isZero();
	}

	@Test
	void rejectsAnInvalidUpdateBody() throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, WorkOrderStatus.APPOINTMENT);

		mockMvc.perform(put("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("complaint", "x".repeat(2001), "mechanicId", -3))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors.length()").value(2))
				.andExpect(jsonPath("$.errors[0].field").value("complaint"))
				.andExpect(jsonPath("$.errors[1].field").value("mechanicId"));
	}

	@Test
	void answers404ForAnUnknownCustomerVehicleOrMechanicOnCreate() throws Exception {
		postOrder(adminAuth, create(alice, alicesCar, "x", null), Map.of("customerId", 999999))
				.andExpect(status().isNotFound());
		postOrder(adminAuth, create(alice, alicesCar, "x", null), Map.of("vehicleId", 999999))
				.andExpect(status().isNotFound());
		postOrder(adminAuth, create(alice, alicesCar, "x", null), Map.of("mechanicId", 999999))
				.andExpect(status().isNotFound());
		assertThat(orders.count()).isZero();
	}

	@Test
	void answers409ForAVehicleOfAnotherCustomer() throws Exception {
		postOrder(adminAuth, create(alice, bobsCar, "x", null), Map.of())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		assertThat(orders.count()).isZero();
	}

	@Test
	void answers409ForADeletedCustomerAndForADeletedVehicle() throws Exception {
		mockMvc.perform(delete("/api/vehicles/{id}", alicesCar.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		postOrder(adminAuth, create(alice, alicesCar, "x", null), Map.of())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));

		mockMvc.perform(delete("/api/customers/{id}", bob.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		postOrder(adminAuth, create(bob, bobsCar, "x", null), Map.of())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		assertThat(orders.count()).isZero();
	}

	@Test
	void answers409ForAnInactiveMechanicAndForAnEmployeeThatIsNotAMechanic() throws Exception {
		olga.setActive(false);
		employees.saveAndFlush(olga);

		postOrder(adminAuth, create(alice, alicesCar, "x", olga.getId()), Map.of())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		postOrder(adminAuth, create(alice, alicesCar, "x", adminEmployee.getId()), Map.of())
				.andExpect(status().isConflict());
		assertThat(orders.count()).isZero();
	}

	@Test
	void answers409ForAnAdminTokenWhoseEmployeeDoesNotExist() throws Exception {
		String ghost = token("ghost", Role.ADMIN, 888888L, null);

		postOrder(ghost, create(alice, alicesCar, "x", null), Map.of())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		assertThat(orders.count()).isZero();
	}

	// read: visibility per role and relationship

	@Test
	void letsTheAssignedMechanicReadTheOrderWithNotesAndCustomerNameButNoContactData() throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, WorkOrderStatus.IN_PROGRESS);
		order.setDiagnosticNotes("Front pads worn to 2 mm");
		orders.saveAndFlush(order);

		String response = mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", marioAuth))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		JsonNode root = json.readTree(response);
		assertThat(root.get("diagnosticNotes").asString()).isEqualTo("Front pads worn to 2 mm");
		assertThat(root.get("customer").get("fullName").asString()).isEqualTo("Alice Example");
		assertThat(root.get("customer").has("phone")).isFalse();
		assertThat(root.get("customer").has("email")).isFalse();
		assertThat(root.get("vehicle").get("licensePlate").asString()).isEqualTo("ABC-1234");
		assertThat(root.get("advisor").has("hourlyRate")).isFalse();
	}

	@Test
	void deniesAnotherMechanicAndAnUnassignedOrderToAMechanic() throws Exception {
		WorkOrder assigned = seedOrder(alice, alicesCar, mario, WorkOrderStatus.IN_PROGRESS);
		WorkOrder unassigned = seedOrder(alice, alicesCar, null, WorkOrderStatus.APPOINTMENT);

		mockMvc.perform(get("/api/work-orders/{id}", assigned.getId()).header("Authorization", olgaAuth))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
		mockMvc.perform(get("/api/work-orders/{id}", unassigned.getId()).header("Authorization", marioAuth))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	@Test
	void letsTheCustomerTheOrderWasPlacedUnderReadItWithoutDiagnosticNotes() throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, WorkOrderStatus.IN_PROGRESS);
		order.setDiagnosticNotes("Internal: customer is slow to pay");
		orders.saveAndFlush(order);

		String response = mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(order.getId()))
				.andExpect(jsonPath("$.status").value("IN_PROGRESS"))
				.andExpect(jsonPath("$.complaint").value("Strange noise when braking"))
				.andExpect(jsonPath("$.vehicle.licensePlate").value("ABC-1234"))
				.andReturn().getResponse().getContentAsString();

		JsonNode root = json.readTree(response);
		assertThat(root.has("diagnosticNotes")).as("the field is absent, not null").isFalse();
		assertThat(response).doesNotContain("diagnosticNotes").doesNotContain("Internal: customer is slow to pay");
		assertThat(root.has("photos")).isFalse();
		assertThat(root.get("mechanicName").asString()).isEqualTo("Mario Mechanic");
		assertThat(root.get("advisorName").asString()).isEqualTo("Ada Admin");
		assertThat(root.has("mechanic")).isFalse();
		assertThat(root.has("advisor")).isFalse();
		assertThat(root.get("customer").has("phone")).isFalse();
	}

	@Test
	void deniesAnotherCustomer() throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, WorkOrderStatus.IN_PROGRESS);

		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", bobAuth))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	@Test
	void keysCustomerVisibilityOnTheOrdersCustomerAndNotOnWhoOwnsTheVehicleNow() throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, WorkOrderStatus.READY);
		alicesCar.setCustomer(bob);
		vehicles.saveAndFlush(alicesCar);

		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", bobAuth))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(order.getId()));
		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customer.id").value(alice.getId()));
	}

	@Test
	void givesAMechanicAndACustomerTheSameAnswerForAnUnknownIdAsForAnOrderTheyMayNotSee() throws Exception {
		WorkOrder others = seedOrder(alice, alicesCar, mario, WorkOrderStatus.IN_PROGRESS);

		for (String auth : new String[] {olgaAuth, bobAuth}) {
			JsonNode hidden = parse(mockMvc.perform(get("/api/work-orders/{id}", others.getId()).header("Authorization", auth))
					.andExpect(status().isForbidden()).andReturn());
			JsonNode unknown = parse(mockMvc.perform(get("/api/work-orders/{id}", 999999).header("Authorization", auth))
					.andExpect(status().isForbidden()).andReturn());

			assertThat(unknown.get("type")).isEqualTo(hidden.get("type"));
			assertThat(unknown.get("title")).isEqualTo(hidden.get("title"));
			assertThat(unknown.get("status")).isEqualTo(hidden.get("status"));
			assertThat(unknown.get("detail")).isEqualTo(hidden.get("detail"));
		}
	}

	@Test
	void answers401WithoutATokenOnEveryEndpoint() throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, WorkOrderStatus.APPOINTMENT);

		mockMvc.perform(post("/api/work-orders").contentType(MediaType.APPLICATION_JSON)
						.content(body(create(alice, alicesCar, "x", null))))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "unauthenticated"));
		mockMvc.perform(get("/api/work-orders/{id}", order.getId()))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(put("/api/work-orders/{id}", order.getId()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"complaint\":\"x\"}"))
				.andExpect(status().isUnauthorized());
	}

	// writes are ADMIN only

	static Stream<Arguments> nonAdminCallers() {
		return Stream.of(Arguments.of("assigned mechanic", "mario"), Arguments.of("other mechanic", "olga"),
				Arguments.of("owner customer", "alice"), Arguments.of("other customer", "bob"));
	}

	@ParameterizedTest(name = "{0} gets 403 on POST and PUT")
	@MethodSource("nonAdminCallers")
	void refusesNonAdminsOnPostAndPutAndChangesNothing(String caller, String key) throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, WorkOrderStatus.APPOINTMENT);
		String auth = switch (key) {
			case "mario" -> marioAuth;
			case "olga" -> olgaAuth;
			case "alice" -> aliceAuth;
			default -> bobAuth;
		};

		mockMvc.perform(post("/api/work-orders").header("Authorization", auth)
						.contentType(MediaType.APPLICATION_JSON).content(body(create(alice, alicesCar, "x", null))))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
		mockMvc.perform(put("/api/work-orders/{id}", order.getId()).header("Authorization", auth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("complaint", "Changed by " + caller, "mechanicId", olga.getId()))))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));

		assertThat(orders.count()).isEqualTo(1);
		WorkOrder unchanged = orders.findById(order.getId()).orElseThrow();
		assertThat(unchanged.getComplaint()).isEqualTo("Strange noise when braking");
		assertThat(unchanged.getMechanic().getId()).isEqualTo(mario.getId());
	}

	// update

	@Test
	void updatesTheComplaintAndTheMechanicAndCannotChangeTheCustomerOrTheVehicle() throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, WorkOrderStatus.WORK_ORDER);
		Map<String, Object> fields = new LinkedHashMap<>();
		fields.put("complaint", "  Brakes squeak and pull left ");
		fields.put("mechanicId", olga.getId());
		fields.put("customerId", bob.getId());
		fields.put("vehicleId", bobsCar.getId());

		mockMvc.perform(put("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(fields)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.complaint").value("Brakes squeak and pull left"))
				.andExpect(jsonPath("$.mechanic.id").value(olga.getId()))
				.andExpect(jsonPath("$.mechanic.fullName").value("Olga Other"))
				.andExpect(jsonPath("$.customer.id").value(alice.getId()))
				.andExpect(jsonPath("$.vehicle.id").value(alicesCar.getId()))
				.andExpect(jsonPath("$.status").value("WORK_ORDER"));

		assertThat(jdbc.queryForObject("select customer_id from work_order where id = ?", Long.class, order.getId()))
				.isEqualTo(alice.getId());
		assertThat(jdbc.queryForObject("select vehicle_id from work_order where id = ?", Long.class, order.getId()))
				.isEqualTo(alicesCar.getId());
		assertThat(jdbc.queryForObject("select mechanic_id from work_order where id = ?", Long.class, order.getId()))
				.isEqualTo(olga.getId());
		// The previously assigned mechanic loses access, the new one gains it.
		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", marioAuth))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", olgaAuth))
				.andExpect(status().isOk());
	}

	@Test
	void rejectsAnInactiveOrNonMechanicAssigneeOnUpdate() throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, WorkOrderStatus.WORK_ORDER);
		olga.setActive(false);
		employees.saveAndFlush(olga);

		for (Long assignee : new Long[] {olga.getId(), adminEmployee.getId()}) {
			mockMvc.perform(put("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth)
							.contentType(MediaType.APPLICATION_JSON)
							.content(body(Map.of("complaint", "Changed", "mechanicId", assignee))))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		}
		mockMvc.perform(put("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("complaint", "Changed", "mechanicId", 999999))))
				.andExpect(status().isNotFound());
		assertThat(orders.findById(order.getId()).orElseThrow().getMechanic().getId()).isEqualTo(mario.getId());
	}

	@Test
	void keepsAnOrderThatHasLeftAppointmentFromLosingItsMechanicOrComplaintButLetsAnAppointmentDoSo() throws Exception {
		WorkOrder opened = seedOrder(alice, alicesCar, mario, WorkOrderStatus.WORK_ORDER);
		WorkOrder appointment = seedOrder(alice, alicesCar, mario, WorkOrderStatus.APPOINTMENT);

		mockMvc.perform(put("/api/work-orders/{id}", opened.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"complaint\":\"Still here\"}"))
				.andExpect(status().isConflict());
		mockMvc.perform(put("/api/work-orders/{id}", opened.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"mechanicId\":" + mario.getId() + "}"))
				.andExpect(status().isConflict());
		mockMvc.perform(put("/api/work-orders/{id}", appointment.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isOk());

		assertThat(orders.findById(appointment.getId()).orElseThrow().getMechanic()).isNull();
	}

	@ParameterizedTest(name = "PUT on a {0} order is refused with 409")
	@EnumSource(value = WorkOrderStatus.class, names = {"READY", "PAID", "CLOSED", "CANCELLED"})
	void rejectsAnUpdateOnceTheOrderIsReadyOrLater(WorkOrderStatus status) throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, status);

		mockMvc.perform(put("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("complaint", "Too late", "mechanicId", olga.getId()))))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));

		WorkOrder unchanged = orders.findById(order.getId()).orElseThrow();
		assertThat(unchanged.getComplaint()).isEqualTo("Strange noise when braking");
		assertThat(unchanged.getMechanic().getId()).isEqualTo(mario.getId());
		assertThat(unchanged.getStatus()).isEqualTo(status);
	}

	@ParameterizedTest(name = "PUT on a {0} order succeeds")
	@EnumSource(value = WorkOrderStatus.class, names = {"APPOINTMENT", "WORK_ORDER", "IN_PROGRESS", "ON_HOLD"})
	void acceptsAnUpdateInEveryStatusBeforeReady(WorkOrderStatus status) throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, status);

		mockMvc.perform(put("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("complaint", "Changed", "mechanicId", mario.getId()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.complaint").value("Changed"))
				.andExpect(jsonPath("$.status").value(status.name()));
	}

	// soft-deleted customer and vehicle

	@Test
	void keepsTheOrderReadableForAnAdminAndTheAssignedMechanicWhenCustomerAndVehicleAreSoftDeleted() throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, WorkOrderStatus.IN_PROGRESS);

		mockMvc.perform(delete("/api/customers/{id}", alice.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		assertThat(jdbc.queryForObject("select deleted from customer where id = ?", Boolean.class, alice.getId())).isTrue();
		assertThat(jdbc.queryForObject("select deleted from vehicle where id = ?", Boolean.class, alicesCar.getId())).isTrue();

		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(order.getId()))
				.andExpect(jsonPath("$.customer.fullName").value("Alice Example"))
				.andExpect(jsonPath("$.customer.deleted").value(true))
				.andExpect(jsonPath("$.vehicle.licensePlate").value("ABC-1234"))
				.andExpect(jsonPath("$.vehicle.deleted").value(true));
		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", marioAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customer.deleted").value(true));
	}

	@Test
	void keepsTheOrderReadableWhenOnlyTheVehicleIsSoftDeleted() throws Exception {
		WorkOrder order = seedOrder(alice, alicesCar, mario, WorkOrderStatus.READY);

		mockMvc.perform(delete("/api/vehicles/{id}", alicesCar.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customer.deleted").value(false))
				.andExpect(jsonPath("$.vehicle.deleted").value(true));
		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vehicle.deleted").value(true));
	}

	// contract

	@Test
	void documentsTheThreeEndpointsInTheOpenApiDescription() throws Exception {
		String docs = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString();

		JsonNode root = json.readTree(docs);
		assertThat(root.at("/paths/~1api~1work-orders/post").isMissingNode()).isFalse();
		assertThat(root.at("/paths/~1api~1work-orders~1{id}/get").isMissingNode()).isFalse();
		assertThat(root.at("/paths/~1api~1work-orders~1{id}/put").isMissingNode()).isFalse();
		assertThat(root.at("/components/schemas/CustomerWorkOrderResponse/properties").has("diagnosticNotes")).isFalse();
		assertThat(root.at("/components/schemas/StaffWorkOrderResponse/properties").has("diagnosticNotes")).isTrue();
	}

	// helpers

	private WorkOrder seedOrder(Customer customer, Vehicle vehicle, Employee mechanic, WorkOrderStatus status) {
		WorkOrder order = TestData.workOrder(customer, vehicle, adminEmployee);
		order.setMechanic(mechanic);
		order.setStatus(status);
		return orders.saveAndFlush(order);
	}

	private static Map<String, Object> create(Customer customer, Vehicle vehicle, String complaint, Long mechanicId) {
		Map<String, Object> fields = new LinkedHashMap<>();
		fields.put("customerId", customer.getId());
		fields.put("vehicleId", vehicle.getId());
		fields.put("complaint", complaint);
		fields.put("mechanicId", mechanicId);
		return fields;
	}

	private ResultActions postOrder(String auth, Map<String, Object> base, Map<String, Object> overrides) throws Exception {
		Map<String, Object> fields = new LinkedHashMap<>(base);
		fields.putAll(overrides);
		return mockMvc.perform(post("/api/work-orders").header("Authorization", auth)
				.contentType(MediaType.APPLICATION_JSON).content(body(fields)));
	}

	private JsonNode parse(MvcResult result) throws Exception {
		return json.readTree(result.getResponse().getContentAsString());
	}

	private String token(String username, Role role, Long employeeId, Long customerId) {
		AccountUserDetails details = new AccountUserDetails(username, "not-a-real-hash", 9000L + username.length(), role,
				employeeId, customerId, true);
		return "Bearer " + jwtService.issue(details).accessToken();
	}

	private String body(Map<String, Object> fields) {
		return json.writeValueAsString(fields);
	}

}
