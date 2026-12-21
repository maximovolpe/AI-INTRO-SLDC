package com.epam.carrepair.security;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.LineItem;
import com.epam.carrepair.entity.Part;
import com.epam.carrepair.entity.Payment;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.entity.WorkOrderPhoto;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PartRepository;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.RepairServiceRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.repository.WorkOrderPhotoRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.storage.FileStorageService;
import com.epam.carrepair.support.ImageFixtures;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The role and object-level access rules of every endpoint of the API in one table (AC-4): each documented operation is
 * called by seven callers (anonymous, ADMIN, the assigned mechanic, another mechanic, the customer who owns the vehicle
 * and placed the orders, another customer, and the former owner of the vehicle after an ownership transfer) and must
 * answer with exactly the status of the table. Allowed calls carry valid bodies against a fixture in the state the
 * operation needs, so an allowed caller gets the success status, never a 400 or 409 that would hide a missing rule.
 *
 * <p>The operations are enumerated from {@code /v3/api-docs}; {@link #theTableListsExactlyTheDocumentedOperations()}
 * fails as soon as an endpoint exists that the table does not judge (or the table names one that no longer exists).
 *
 * <p>The class is {@code @Transactional}: the fixture and every change a request makes are rolled back after each call,
 * so the 385 calls are independent and nothing is committed ({@code AdminBootstrapRunnerIT} is unaffected). Tokens come
 * from {@link JwtService}; the administrator's and the assigned mechanic's logins are real rows because payments and
 * photos reference the login that recorded them. Files go to a JUnit temp directory.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RbacMatrixIT {

	enum Caller {
		ANONYMOUS, ADMIN, ASSIGNED_MECHANIC, OTHER_MECHANIC, OWNER_CUSTOMER, OTHER_CUSTOMER, FORMER_OWNER
	}

	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String ADMIN_LOGIN = "rbac-admin";
	private static final String ADMIN_PASSWORD = "rbac-admin-password";
	private static final String ADMIN_PASSWORD_HASH = new BCryptPasswordEncoder().encode(ADMIN_PASSWORD);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** The ids of the fixture rows; endpoint requests are built from them. */
	record Fixture(long ownerCustomer, long otherCustomer, long formerOwner, long vehicle, long employee,
			long otherMechanic, long assignedMechanic, long order, long readyOrder, long formerOwnersOrder, long line,
			long payment, long photo, long service, String serviceCode, long unusedService, long part, String partSku,
			long unusedPart) {
	}

	/** One documented operation, how to call it with valid input, and the expected status per caller. */
	record Row(String operation, Function<Fixture, AbstractMockHttpServletRequestBuilder<?>> request,
			Map<Caller, Integer> expected) {
	}

	private static final List<Row> ROWS = table();

	private static List<Row> table() {
		List<Row> rows = new ArrayList<>();
		// authentication
		row(rows, "POST /api/auth/login", f -> post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content(body("username", ADMIN_LOGIN, "password", ADMIN_PASSWORD)), 200, 200, 200, 200, 200, 200, 200);
		row(rows, "GET /api/auth/me", f -> get("/api/auth/me"), 401, 200, 200, 200, 200, 200, 200);

		// customers: ADMIN only, except the history of the customer's own orders
		adminOnly(rows, "POST /api/customers", 201, f -> post("/api/customers").contentType(MediaType.APPLICATION_JSON)
				.content(body("fullName", "Rbac Newcomer", "phone", "+34611000999")));
		adminOnly(rows, "GET /api/customers", 200, f -> get("/api/customers"));
		adminOnly(rows, "GET /api/customers/{id}", 200, f -> get("/api/customers/{id}", f.ownerCustomer()));
		adminOnly(rows, "PUT /api/customers/{id}", 200, f -> put("/api/customers/{id}", f.ownerCustomer())
				.contentType(MediaType.APPLICATION_JSON).content(body("fullName", "Rbac Owner Renamed", "phone", "+34611000002")));
		adminOnly(rows, "DELETE /api/customers/{id}", 204, f -> delete("/api/customers/{id}", f.ownerCustomer()));
		row(rows, "GET /api/customers/{id}/work-orders", f -> get("/api/customers/{id}/work-orders", f.ownerCustomer()),
				401, 200, 403, 403, 200, 403, 403);
		adminOnly(rows, "POST /api/customers/{id}/account", 201, f -> post("/api/customers/{id}/account", f.otherCustomer())
				.contentType(MediaType.APPLICATION_JSON).content(body("username", "rbac-other-login", "password", "long-enough-pw")));
		adminOnly(rows, "PUT /api/customers/{id}/account", 200, f -> put("/api/customers/{id}/account", f.ownerCustomer())
				.contentType(MediaType.APPLICATION_JSON).content(body("enabled", false)));

		// employees: ADMIN only
		adminOnly(rows, "POST /api/employees", 201, f -> post("/api/employees").contentType(MediaType.APPLICATION_JSON)
				.content(body("fullName", "Rbac New Mechanic", "role", "MECHANIC", "hourlyRate", "20.00")));
		adminOnly(rows, "GET /api/employees", 200, f -> get("/api/employees"));
		adminOnly(rows, "GET /api/employees/{id}", 200, f -> get("/api/employees/{id}", f.employee()));
		adminOnly(rows, "PUT /api/employees/{id}", 200, f -> put("/api/employees/{id}", f.employee())
				.contentType(MediaType.APPLICATION_JSON)
				.content(body("fullName", "Rbac Spare Renamed", "role", "MECHANIC", "hourlyRate", "21.00", "active", true)));
		adminOnly(rows, "DELETE /api/employees/{id}", 204, f -> delete("/api/employees/{id}", f.employee()));
		adminOnly(rows, "POST /api/employees/{id}/account", 201, f -> post("/api/employees/{id}/account", f.employee())
				.contentType(MediaType.APPLICATION_JSON).content(body("username", "rbac-spare-login", "password", "long-enough-pw")));
		adminOnly(rows, "PUT /api/employees/{id}/account", 200, f -> put("/api/employees/{id}/account", f.otherMechanic())
				.contentType(MediaType.APPLICATION_JSON).content(body("enabled", false)));

		// vehicles: writes ADMIN only; reads ADMIN and the current owner; every customer may list (their own)
		adminOnly(rows, "POST /api/vehicles", 201, f -> post("/api/vehicles").contentType(MediaType.APPLICATION_JSON)
				.content(vehicleBody(f.otherCustomer(), "RBACN000000000009", "RB-NEW")));
		row(rows, "GET /api/vehicles", f -> get("/api/vehicles"), 401, 200, 403, 403, 200, 200, 200);
		row(rows, "GET /api/vehicles/{id}", f -> get("/api/vehicles/{id}", f.vehicle()), 401, 200, 403, 403, 200, 403, 403);
		row(rows, "GET /api/vehicles/{id}/work-orders", f -> get("/api/vehicles/{id}/work-orders", f.vehicle()),
				401, 200, 403, 403, 200, 403, 403);
		adminOnly(rows, "PUT /api/vehicles/{id}", 200, f -> put("/api/vehicles/{id}", f.vehicle())
				.contentType(MediaType.APPLICATION_JSON).content(vehicleBody(f.ownerCustomer(), "RBACV000000000001", "RB-0001")));
		adminOnly(rows, "DELETE /api/vehicles/{id}", 204, f -> delete("/api/vehicles/{id}", f.vehicle()));
		adminOnly(rows, "PUT /api/vehicles/{id}/photo", 204, f -> multipart(HttpMethod.PUT, "/api/vehicles/{id}/photo", f.vehicle())
				.file(png()));
		row(rows, "GET /api/vehicles/{id}/photo", f -> get("/api/vehicles/{id}/photo", f.vehicle()), 401, 200, 403, 403, 200, 403, 403);

		// price list: writes ADMIN only, reads staff
		adminOnly(rows, "POST /api/services", 201, f -> post("/api/services").contentType(MediaType.APPLICATION_JSON)
				.content(body("code", "RBAC-NEW", "name", "New job", "standardHours", "1.00", "price", "10.00")));
		row(rows, "GET /api/services", f -> get("/api/services"), 401, 200, 200, 200, 403, 403, 403);
		row(rows, "GET /api/services/{id}", f -> get("/api/services/{id}", f.service()), 401, 200, 200, 200, 403, 403, 403);
		adminOnly(rows, "PUT /api/services/{id}", 200, f -> put("/api/services/{id}", f.service()).contentType(MediaType.APPLICATION_JSON)
				.content(body("code", f.serviceCode(), "name", "Brake job", "standardHours", "1.50", "price", "50.00", "active", true)));
		adminOnly(rows, "DELETE /api/services/{id}", 204, f -> delete("/api/services/{id}", f.unusedService()));
		adminOnly(rows, "POST /api/parts", 201, f -> post("/api/parts").contentType(MediaType.APPLICATION_JSON)
				.content(body("sku", "RBAC-NEWPART", "name", "New part", "purchasePrice", "1.00", "salePrice", "2.00")));
		row(rows, "GET /api/parts", f -> get("/api/parts"), 401, 200, 200, 200, 403, 403, 403);
		row(rows, "GET /api/parts/{id}", f -> get("/api/parts/{id}", f.part()), 401, 200, 200, 200, 403, 403, 403);
		adminOnly(rows, "PUT /api/parts/{id}", 200, f -> put("/api/parts/{id}", f.part()).contentType(MediaType.APPLICATION_JSON)
				.content(body("sku", f.partSku(), "name", "Brake pad", "purchasePrice", "6.40", "salePrice", "12.99", "active", true)));
		adminOnly(rows, "DELETE /api/parts/{id}", 204, f -> delete("/api/parts/{id}", f.unusedPart()));

		// work orders: everybody lists (scoped); a single order is readable by ADMIN, its mechanic and its customer
		adminOnly(rows, "POST /api/work-orders", 201, f -> post("/api/work-orders").contentType(MediaType.APPLICATION_JSON)
				.content(body("customerId", f.ownerCustomer(), "vehicleId", f.vehicle(), "complaint", "Rattle")));
		row(rows, "GET /api/work-orders", f -> get("/api/work-orders"), 401, 200, 200, 200, 200, 200, 200);
		row(rows, "GET /api/work-orders/{id}", f -> get("/api/work-orders/{id}", f.order()), 401, 200, 200, 403, 200, 403, 403);
		adminOnly(rows, "PUT /api/work-orders/{id}", 200, f -> put("/api/work-orders/{id}", f.order())
				.contentType(MediaType.APPLICATION_JSON)
				.content(body("complaint", "Brakes squeal loudly", "mechanicId", f.assignedMechanic())));

		// line items: ADMIN and the assigned mechanic (the order is in progress)
		row(rows, "POST /api/work-orders/{id}/line-items", f -> post("/api/work-orders/{id}/line-items", f.order())
				.contentType(MediaType.APPLICATION_JSON).content(body("serviceId", f.service(), "quantity", 1)),
				401, 201, 201, 403, 403, 403, 403);
		row(rows, "PUT /api/work-orders/{id}/line-items/{lineId}", f -> put("/api/work-orders/{id}/line-items/{lineId}", f.order(),
				f.line()).contentType(MediaType.APPLICATION_JSON).content(body("quantity", 2)), 401, 200, 200, 403, 403, 403, 403);
		row(rows, "DELETE /api/work-orders/{id}/line-items/{lineId}", f -> delete("/api/work-orders/{id}/line-items/{lineId}",
				f.order(), f.line()), 401, 200, 200, 403, 403, 403, 403);

		// payments: writes ADMIN only (never a mechanic, AC-4); the list also for the order's customer
		adminOnly(rows, "POST /api/work-orders/{id}/payments", 201, f -> post("/api/work-orders/{id}/payments", f.readyOrder())
				.contentType(MediaType.APPLICATION_JSON).content(body("amount", "10.00")));
		adminOnly(rows, "PUT /api/work-orders/{id}/payments/{paymentId}", 200, f -> put("/api/work-orders/{id}/payments/{paymentId}",
				f.readyOrder(), f.payment()).contentType(MediaType.APPLICATION_JSON).content(body("amount", "30.00")));
		adminOnly(rows, "DELETE /api/work-orders/{id}/payments/{paymentId}", 200, f -> delete(
				"/api/work-orders/{id}/payments/{paymentId}", f.readyOrder(), f.payment()).param("reason", "Refunded in cash"));
		row(rows, "GET /api/work-orders/{id}/payments", f -> get("/api/work-orders/{id}/payments", f.readyOrder()),
				401, 200, 403, 403, 200, 403, 403);

		// transitions
		row(rows, "POST /api/work-orders/{id}/transitions", f -> post("/api/work-orders/{id}/transitions", f.order())
				.contentType(MediaType.APPLICATION_JSON).content(body("to", "ON_HOLD", "reason", "Waiting for parts")),
				401, 200, 200, 403, 403, 403, 403);
		row(rows, "GET /api/work-orders/{id}/allowed-transitions", f -> get("/api/work-orders/{id}/allowed-transitions", f.order()),
				401, 200, 200, 403, 200, 403, 403);

		// diagnostics: staff of the order only; customers never
		row(rows, "PUT /api/work-orders/{id}/diagnostic-notes", f -> put("/api/work-orders/{id}/diagnostic-notes", f.order())
				.contentType(MediaType.APPLICATION_JSON).content(body("notes", "Pads worn")), 401, 200, 200, 403, 403, 403, 403);
		row(rows, "POST /api/work-orders/{id}/photos", f -> multipart("/api/work-orders/{id}/photos", f.order()).file(png()),
				401, 201, 201, 403, 403, 403, 403);
		row(rows, "GET /api/work-orders/{id}/photos", f -> get("/api/work-orders/{id}/photos", f.order()),
				401, 200, 200, 403, 403, 403, 403);
		row(rows, "GET /api/work-orders/{id}/photos/{photoId}", f -> get("/api/work-orders/{id}/photos/{photoId}", f.order(),
				f.photo()), 401, 200, 200, 403, 403, 403, 403);
		adminOnly(rows, "DELETE /api/work-orders/{id}/photos/{photoId}", 204, f -> delete("/api/work-orders/{id}/photos/{photoId}",
				f.order(), f.photo()));

		// audit log and search: ADMIN only
		adminOnly(rows, "GET /api/audit-log", 200, f -> get("/api/audit-log"));
		adminOnly(rows, "GET /api/search", 200, f -> get("/api/search").param("q", "Rbac"));
		return List.copyOf(rows);
	}

	@TempDir
	static Path storage;

	@DynamicPropertySource
	static void storageRoot(DynamicPropertyRegistry registry) {
		registry.add("app.storage.root", () -> storage.resolve("uploads").toString());
	}

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private FileStorageService fileStorage;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private UserAccountRepository accounts;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private WorkOrderRepository orders;
	@Autowired
	private LineItemRepository lines;
	@Autowired
	private PaymentRepository payments;
	@Autowired
	private WorkOrderPhotoRepository photos;
	@Autowired
	private RepairServiceRepository services;
	@Autowired
	private PartRepository parts;

	private Fixture fixture;
	private final Map<Caller, String> tokens = new EnumMap<>(Caller.class);

	/**
	 * Customer A owned the vehicle and had an order placed under their name (closed); the vehicle was then transferred
	 * to customer B through the API. B has an order in progress (assigned mechanic, one line, one photo) and a ready
	 * order with a payment. C is unrelated. A spare employee and catalogue entries that nothing references can be
	 * deleted.
	 */
	@BeforeEach
	void seedTheFixtureAndTheTokens() throws Exception {
		Employee admin = employees.save(TestData.employee().fullName("Rbac Admin").role(Role.ADMIN).build());
		UserAccount adminAccount = accounts.save(UserAccount.forEmployee(ADMIN_LOGIN, ADMIN_PASSWORD_HASH, admin));
		Employee assigned = employees.save(TestData.employee().fullName("Rbac Assigned Mechanic").build());
		UserAccount assignedAccount = accounts.save(TestData.accountFor(assigned, "rbac-assigned"));
		Employee other = employees.save(TestData.employee().fullName("Rbac Other Mechanic").build());
		UserAccount otherAccount = accounts.save(TestData.accountFor(other, "rbac-other"));
		Employee spare = employees.save(TestData.employee().fullName("Rbac Spare Mechanic").build());

		Customer formerOwner = customers.save(TestData.customer().fullName("Rbac Former Owner").phone("+34611000001").build());
		Customer owner = customers.save(TestData.customer().fullName("Rbac Owner").phone("+34611000002").build());
		Customer otherCustomer = customers.save(TestData.customer().fullName("Rbac Other Customer").phone("+34611000003")
				.build());
		UserAccount ownerAccount = accounts.save(TestData.accountForCustomer(owner.getId(), "rbac-owner"));
		Vehicle vehicle = vehicles.save(TestData.vehicle(formerOwner).vin("RBACV000000000001").licensePlate("RB-0001").build());
		vehicles.save(TestData.vehicle(otherCustomer).vin("RBACC000000000002").licensePlate("RB-0002").build());

		RepairService brakeJob = services.save(TestData.repairService().code("RBAC-BRAKE").name("Brake job").price("50.00")
				.build());
		RepairService unusedService = services.save(TestData.repairService().code("RBAC-UNUSED").build());
		Part pad = parts.save(TestData.part().sku("RBAC-PAD").name("Brake pad").build());
		Part unusedPart = parts.save(TestData.part().sku("RBAC-UNUSEDPART").build());

		WorkOrder formerOwnersOrder = TestData.workOrder(formerOwner, vehicle, admin);
		formerOwnersOrder.setMechanic(assigned);
		formerOwnersOrder.setStatus(WorkOrderStatus.CLOSED);
		formerOwnersOrder = orders.saveAndFlush(formerOwnersOrder);

		String adminToken = token(ADMIN_LOGIN, adminAccount.getId(), Role.ADMIN, admin.getId(), null);
		mockMvc.perform(put("/api/vehicles/{id}", vehicle.getId()).header("Authorization", adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content(vehicleBody(owner.getId(), "RBACV000000000001", "RB-0001")))
				.andExpect(status().isOk());
		vehicle = vehicles.findById(vehicle.getId()).orElseThrow();
		vehicle.setPhotoPath(fileStorage.store(new ByteArrayInputStream(ImageFixtures.png())).key());

		WorkOrder order = TestData.workOrder(owner, vehicle, admin);
		order.setMechanic(assigned);
		order.setStatus(WorkOrderStatus.IN_PROGRESS);
		order.setTotal(new BigDecimal("50.00"));
		order = orders.saveAndFlush(order);
		LineItem line = lines.save(TestData.serviceLine(order, brakeJob, "1", "50.00"));
		String photoKey = fileStorage.store(new ByteArrayInputStream(ImageFixtures.png())).key();
		WorkOrderPhoto photo = photos.save(new WorkOrderPhoto(order, photoKey, "image/png", adminAccount, TestData.NOW));

		WorkOrder readyOrder = TestData.workOrder(owner, vehicle, admin);
		readyOrder.setMechanic(assigned);
		readyOrder.setStatus(WorkOrderStatus.READY);
		readyOrder.setTotal(new BigDecimal("100.00"));
		readyOrder = orders.saveAndFlush(readyOrder);
		lines.save(TestData.serviceLine(readyOrder, brakeJob, "2", "50.00"));
		Payment payment = payments.saveAndFlush(TestData.payment(readyOrder, "40.00", adminAccount));

		fixture = new Fixture(owner.getId(), otherCustomer.getId(), formerOwner.getId(), vehicle.getId(), spare.getId(),
				other.getId(), assigned.getId(), order.getId(), readyOrder.getId(), formerOwnersOrder.getId(), line.getId(),
				payment.getId(), photo.getId(), brakeJob.getId(), brakeJob.getCode(), unusedService.getId(), pad.getId(),
				pad.getSku(), unusedPart.getId());

		tokens.put(Caller.ADMIN, adminToken);
		tokens.put(Caller.ASSIGNED_MECHANIC, token("rbac-assigned", assignedAccount.getId(), Role.MECHANIC, assigned.getId(),
				null));
		tokens.put(Caller.OTHER_MECHANIC, token("rbac-other", otherAccount.getId(), Role.MECHANIC, other.getId(), null));
		tokens.put(Caller.OWNER_CUSTOMER, token("rbac-owner", ownerAccount.getId(), Role.CUSTOMER, null, owner.getId()));
		tokens.put(Caller.OTHER_CUSTOMER, token("rbac-other-customer", 990_101L, Role.CUSTOMER, null, otherCustomer.getId()));
		tokens.put(Caller.FORMER_OWNER, token("rbac-former-owner", 990_102L, Role.CUSTOMER, null, formerOwner.getId()));
	}

	// the matrix

	static Stream<Arguments> everyOperationForEveryCaller() {
		return ROWS.stream().flatMap(row -> row.expected().entrySet().stream()
				.map(entry -> Arguments.of(row.operation(), entry.getKey(), entry.getValue())));
	}

	@ParameterizedTest(name = "{0} as {1} -> {2}")
	@MethodSource("everyOperationForEveryCaller")
	void answersEveryCallerWithTheStatusOfTheTable(String operation, Caller caller, int expected) throws Exception {
		AbstractMockHttpServletRequestBuilder<?> request = rowFor(operation).request().apply(fixture);
		if (caller != Caller.ANONYMOUS) {
			request.header("Authorization", tokens.get(caller));
		}

		MvcResult result = mockMvc.perform(request).andReturn();

		int actual = result.getResponse().getStatus();
		assertThat(actual).as("%s as %s: %s", operation, caller, result.getResponse().getContentAsString())
				.isEqualTo(expected);
		if (expected == 401 || expected == 403) {
			assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
			JsonNode problem = JSON.readTree(result.getResponse().getContentAsString());
			assertThat(problem.get("status").asInt()).isEqualTo(expected);
			assertThat(problem.get("type").asString())
					.isEqualTo(URN_PREFIX + (expected == 401 ? "unauthenticated" : "access-denied"));
		}
	}

	@Test
	void theTableListsExactlyTheDocumentedOperations() throws Exception {
		JsonNode docs = JSON.readTree(mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString());
		Set<String> documented = new TreeSet<>();
		for (Map.Entry<String, JsonNode> path : docs.get("paths").properties()) {
			for (Iterator<String> methods = path.getValue().propertyNames().iterator(); methods.hasNext(); ) {
				documented.add(methods.next().toUpperCase() + " " + path.getKey());
			}
		}
		Set<String> judged = ROWS.stream().map(Row::operation).collect(Collectors.toCollection(TreeSet::new));

		assertThat(judged).as("operations of the table").hasSize(ROWS.size());
		assertThat(judged).isEqualTo(documented);
		assertThat(ROWS).allSatisfy(row -> assertThat(row.expected()).containsOnlyKeys(Caller.values()));
	}

	// the named scenarios of AC-4, beyond the status of each single call

	@Test
	void showsEveryCustomerOnlyTheirOwnOrdersAndVehiclesInTheLists() throws Exception {
		assertThat(ids(Caller.OWNER_CUSTOMER, "/api/work-orders")).containsExactlyInAnyOrder(fixture.order(),
				fixture.readyOrder());
		assertThat(ids(Caller.FORMER_OWNER, "/api/work-orders")).containsExactly(fixture.formerOwnersOrder());
		assertThat(ids(Caller.OTHER_CUSTOMER, "/api/work-orders")).isEmpty();

		assertThat(ids(Caller.OWNER_CUSTOMER, "/api/vehicles")).containsExactly(fixture.vehicle());
		assertThat(ids(Caller.FORMER_OWNER, "/api/vehicles")).isEmpty();
		assertThat(ids(Caller.OTHER_CUSTOMER, "/api/vehicles")).hasSize(1).doesNotContain(fixture.vehicle());

		assertThat(statusFor(Caller.OTHER_CUSTOMER, "/api/vehicles?customerId=" + fixture.ownerCustomer())).isEqualTo(403);
		assertThat(ids(Caller.OTHER_CUSTOMER, "/api/work-orders?customerId=" + fixture.ownerCustomer())).isEmpty();
		assertThat(statusFor(Caller.OTHER_CUSTOMER, "/api/customers/" + fixture.ownerCustomer() + "/work-orders"))
				.isEqualTo(403);
	}

	@Test
	void letsTheFormerOwnerKeepTheirOrdersButNotTheVehicle() throws Exception {
		String order = "/api/work-orders/" + fixture.formerOwnersOrder();
		assertThat(statusFor(Caller.FORMER_OWNER, order)).isEqualTo(200);
		assertThat(statusFor(Caller.FORMER_OWNER, order + "/allowed-transitions")).isEqualTo(200);
		assertThat(statusFor(Caller.FORMER_OWNER, order + "/payments")).isEqualTo(200);
		assertThat(ids(Caller.FORMER_OWNER, "/api/customers/" + fixture.formerOwner() + "/work-orders"))
				.containsExactly(fixture.formerOwnersOrder());

		String vehicle = "/api/vehicles/" + fixture.vehicle();
		assertThat(statusFor(Caller.FORMER_OWNER, vehicle)).isEqualTo(403);
		assertThat(statusFor(Caller.FORMER_OWNER, vehicle + "/work-orders")).isEqualTo(403);
		assertThat(statusFor(Caller.FORMER_OWNER, vehicle + "/photo")).isEqualTo(403);
	}

	@Test
	void neverShowsTheNewOwnerThePreviousOwnersOrders() throws Exception {
		String previous = "/api/work-orders/" + fixture.formerOwnersOrder();
		assertThat(statusFor(Caller.OWNER_CUSTOMER, previous)).isEqualTo(403);
		assertThat(statusFor(Caller.OWNER_CUSTOMER, previous + "/allowed-transitions")).isEqualTo(403);
		assertThat(statusFor(Caller.OWNER_CUSTOMER, previous + "/payments")).isEqualTo(403);
		assertThat(statusFor(Caller.OWNER_CUSTOMER, "/api/customers/" + fixture.formerOwner() + "/work-orders")).isEqualTo(403);

		assertThat(ids(Caller.OWNER_CUSTOMER, "/api/vehicles/" + fixture.vehicle() + "/work-orders"))
				.containsExactlyInAnyOrder(fixture.order(), fixture.readyOrder());
		assertThat(ids(Caller.ADMIN, "/api/vehicles/" + fixture.vehicle() + "/work-orders"))
				.containsExactlyInAnyOrder(fixture.order(), fixture.readyOrder(), fixture.formerOwnersOrder());
	}

	@Test
	void keepsAMechanicToTheirAssignedOrdersAndAwayFromPayments() throws Exception {
		assertThat(ids(Caller.OTHER_MECHANIC, "/api/work-orders")).isEmpty();
		assertThat(ids(Caller.OTHER_MECHANIC, "/api/work-orders?mechanicId=" + fixture.assignedMechanic())).isEmpty();
		assertThat(ids(Caller.ASSIGNED_MECHANIC, "/api/work-orders")).containsExactlyInAnyOrder(fixture.order(),
				fixture.readyOrder(), fixture.formerOwnersOrder());

		long paymentsBefore = payments.count();
		for (Caller mechanic : List.of(Caller.ASSIGNED_MECHANIC, Caller.OTHER_MECHANIC)) {
			MvcResult result = mockMvc.perform(post("/api/work-orders/{id}/payments", fixture.readyOrder())
							.header("Authorization", tokens.get(mechanic)).contentType(MediaType.APPLICATION_JSON)
							.content(body("amount", "60.00")))
					.andReturn();
			assertThat(result.getResponse().getStatus()).isEqualTo(403);
		}
		assertThat(payments.count()).isEqualTo(paymentsBefore);
	}

	// helpers

	private static void row(List<Row> rows, String operation,
			Function<Fixture, AbstractMockHttpServletRequestBuilder<?>> request, int anonymous, int admin, int assignedMechanic, int otherMechanic, int ownerCustomer, int otherCustomer,
			int formerOwner) {
		Map<Caller, Integer> expected = new EnumMap<>(Caller.class);
		expected.put(Caller.ANONYMOUS, anonymous);
		expected.put(Caller.ADMIN, admin);
		expected.put(Caller.ASSIGNED_MECHANIC, assignedMechanic);
		expected.put(Caller.OTHER_MECHANIC, otherMechanic);
		expected.put(Caller.OWNER_CUSTOMER, ownerCustomer);
		expected.put(Caller.OTHER_CUSTOMER, otherCustomer);
		expected.put(Caller.FORMER_OWNER, formerOwner);
		rows.add(new Row(operation, request, Map.copyOf(expected)));
	}

	private static void adminOnly(List<Row> rows, String operation, int success,
			Function<Fixture, AbstractMockHttpServletRequestBuilder<?>> request) {
		row(rows, operation, request, 401, success, 403, 403, 403, 403, 403);
	}

	private static Row rowFor(String operation) {
		return ROWS.stream().filter(row -> row.operation().equals(operation)).findFirst().orElseThrow();
	}

	private static String body(Object... keysAndValues) {
		Map<String, Object> fields = new LinkedHashMap<>();
		for (int i = 0; i < keysAndValues.length; i += 2) {
			fields.put((String) keysAndValues[i], keysAndValues[i + 1]);
		}
		return JSON.writeValueAsString(fields);
	}

	private static String vehicleBody(long customerId, String vin, String plate) {
		return body("customerId", customerId, "make", "Toyota", "model", "Corolla", "vin", vin, "licensePlate", plate,
				"mileage", 42000);
	}

	private static MockMultipartFile png() {
		return new MockMultipartFile("file", "photo.png", "image/png", ImageFixtures.png());
	}

	private String token(String username, Long accountId, Role role, Long employeeId, Long customerId) {
		AccountUserDetails details = new AccountUserDetails(username, "not-a-real-hash", accountId, role, employeeId,
				customerId, true);
		return "Bearer " + jwtService.issue(details).accessToken();
	}

	private int statusFor(Caller caller, String uri) throws Exception {
		return mockMvc.perform(get(uri).header("Authorization", tokens.get(caller))).andReturn().getResponse().getStatus();
	}

	private List<Long> ids(Caller caller, String uri) throws Exception {
		MvcResult result = mockMvc.perform(get(uri).header("Authorization", tokens.get(caller)))
				.andExpect(status().isOk()).andReturn();
		List<Long> ids = new ArrayList<>();
		for (JsonNode item : JSON.readTree(result.getResponse().getContentAsString()).get("content")) {
			ids.add(item.get("id").asLong());
		}
		return ids;
	}

}
