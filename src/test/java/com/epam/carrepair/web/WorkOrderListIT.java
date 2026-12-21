package com.epam.carrepair.web;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The work order list and the customer and vehicle histories through the real filter chain, method security, the query
 * service and the database. Tokens come from {@link JwtService} for accounts that exist only as claims, and every row is
 * created inside the test transaction and rolled back, so no login is left behind for {@code AdminBootstrapRunnerIT}.
 * State is changed through the repositories or the API, never by SQL, because the test and the requests share one
 * persistence context.
 *
 * <pre>
 * o1  alice  carA  mario  APPOINTMENT  2026-12-01T10:00Z
 * o2  alice  carA  mario  IN_PROGRESS  2026-12-05T10:00Z  (diagnostic notes)
 * o3  bob    carB  olga   READY        2026-12-10T10:00Z
 * o4  bob    carB  none   APPOINTMENT  2026-12-15T10:00Z
 * </pre>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class WorkOrderListIT {

	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String LIST = "/api/work-orders";
	private static final Instant D1 = Instant.parse("2026-12-01T10:00:00Z");
	private static final Instant D2 = Instant.parse("2026-12-05T10:00:00Z");
	private static final Instant D3 = Instant.parse("2026-12-10T10:00:00Z");
	private static final Instant D4 = Instant.parse("2026-12-15T10:00:00Z");
	private static final String NOTE = "Internal note: do not show to customers";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JsonMapper json;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private EntityManager entityManager;
	@Autowired
	private EntityManagerFactory entityManagerFactory;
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
	private Vehicle carA;
	private Vehicle carB;
	private WorkOrder o1;
	private WorkOrder o2;
	private WorkOrder o3;
	private WorkOrder o4;

	private String adminAuth;
	private String marioAuth;
	private String olgaAuth;
	private String aliceAuth;
	private String bobAuth;

	@BeforeEach
	void seed() {
		adminEmployee = employees.save(TestData.employee().fullName("Ada Admin").role(Role.ADMIN).build());
		mario = employees.save(TestData.employee().fullName("Mario Mechanic").build());
		olga = employees.save(TestData.employee().fullName("Olga Other").build());
		alice = customers.save(TestData.customer().fullName("Alice Example").phone("+34600111222").build());
		bob = customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());
		carA = vehicles.save(TestData.vehicle(alice).vin("JTDKN3DU0A0000001").licensePlate("ABC-1234").build());
		carB = vehicles.save(TestData.vehicle(bob).vin("WVWZZZ1JZ3W386752").licensePlate("XYZ-9876").build());
		o1 = order(alice, carA, mario, WorkOrderStatus.APPOINTMENT, D1);
		o2 = order(alice, carA, mario, WorkOrderStatus.IN_PROGRESS, D2);
		o2.setDiagnosticNotes(NOTE);
		orders.saveAndFlush(o2);
		o3 = order(bob, carB, olga, WorkOrderStatus.READY, D3);
		o4 = order(bob, carB, null, WorkOrderStatus.APPOINTMENT, D4);

		adminAuth = token("ada", Role.ADMIN, adminEmployee.getId(), null);
		marioAuth = token("mario", Role.MECHANIC, mario.getId(), null);
		olgaAuth = token("olga", Role.MECHANIC, olga.getId(), null);
		aliceAuth = token("alice", Role.CUSTOMER, null, alice.getId());
		bobAuth = token("bob", Role.CUSTOMER, null, bob.getId());
	}

	// the list: ADMIN and the filters

	@Test
	void letsAnAdminListEveryOrderNewestFirstWithPagingMetadata() throws Exception {
		MvcResult result = list(adminAuth, Map.of()).andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(20))
				.andExpect(jsonPath("$.totalElements").value(4))
				.andExpect(jsonPath("$.totalPages").value(1))
				.andReturn();

		JsonNode body = parse(result);
		assertThat(ids(body)).containsExactly(id(o4), id(o3), id(o2), id(o1));
		JsonNode first = body.get("content").get(0);
		assertThat(first.get("status").asString()).isEqualTo("APPOINTMENT");
		assertThat(first.get("customer").get("fullName").asString()).isEqualTo("Bob Example");
		assertThat(first.get("vehicle").get("licensePlate").asString()).isEqualTo("XYZ-9876");
		assertThat(first.get("advisor").get("fullName").asString()).isEqualTo("Ada Admin");
		assertThat(first.get("mechanic").isNull()).isTrue();
		assertThat(body.get("content").get(2).get("diagnosticNotes").asString()).isEqualTo(NOTE);
		assertThat(body.get("content").get(2).get("mechanic").get("fullName").asString()).isEqualTo("Mario Mechanic");
	}

	@Test
	void filtersByStatus() throws Exception {
		assertThat(idsOf(adminAuth, Map.of("status", "APPOINTMENT"))).containsExactly(id(o4), id(o1));
		assertThat(idsOf(adminAuth, Map.of("status", "READY"))).containsExactly(id(o3));
		assertThat(idsOf(adminAuth, Map.of("status", "CLOSED"))).isEmpty();
	}

	@Test
	void includesBothBoundsOfTheDateRangeAndExcludesTheNextSecond() throws Exception {
		assertThat(idsOf(adminAuth, Map.of("from", D2.toString(), "to", D3.toString()))).containsExactly(id(o3), id(o2));
		assertThat(idsOf(adminAuth, Map.of("from", D2.toString(), "to", D2.toString()))).containsExactly(id(o2));
		assertThat(idsOf(adminAuth, Map.of("from", D2.plusSeconds(1).toString(), "to", D3.minusSeconds(1).toString())))
				.isEmpty();
		assertThat(idsOf(adminAuth, Map.of("from", D3.toString()))).containsExactly(id(o4), id(o3));
		assertThat(idsOf(adminAuth, Map.of("to", D2.toString()))).containsExactly(id(o2), id(o1));
	}

	@Test
	void filtersByMechanicVehicleAndCustomerAndCombinesFiltersWithAnd() throws Exception {
		assertThat(idsOf(adminAuth, Map.of("mechanicId", mario.getId().toString()))).containsExactly(id(o2), id(o1));
		assertThat(idsOf(adminAuth, Map.of("vehicleId", carB.getId().toString()))).containsExactly(id(o4), id(o3));
		assertThat(idsOf(adminAuth, Map.of("customerId", alice.getId().toString()))).containsExactly(id(o2), id(o1));
		assertThat(idsOf(adminAuth, Map.of("status", "APPOINTMENT", "mechanicId", mario.getId().toString())))
				.containsExactly(id(o1));
		assertThat(idsOf(adminAuth, Map.of("status", "APPOINTMENT", "vehicleId", carB.getId().toString(), "from",
				D1.toString(), "to", D4.toString()))).containsExactly(id(o4));
		assertThat(idsOf(adminAuth, Map.of("status", "READY", "mechanicId", mario.getId().toString()))).isEmpty();
	}

	@Test
	void ignoresABlankFilterValue() throws Exception {
		assertThat(idsOf(adminAuth, Map.of("status", "", "from", ""))).hasSize(4);
	}

	// the list: scoping

	@Test
	void showsAMechanicOnlyTheirAssignedOrdersWithTotalsThatCountOnlyThose() throws Exception {
		MvcResult result = list(marioAuth, Map.of()).andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(2))
				.andExpect(jsonPath("$.totalPages").value(1))
				.andReturn();

		assertThat(ids(parse(result))).containsExactly(id(o2), id(o1));
		assertThat(idsOf(olgaAuth, Map.of())).containsExactly(id(o3));
		JsonNode notes = parse(result).get("content").get(0);
		assertThat(notes.get("diagnosticNotes").asString()).isEqualTo(NOTE);
	}

	@Test
	void givesAMechanicAnEmptyPageWhenTheyAskForAnotherMechanicOrAnotherMechanicsOrder() throws Exception {
		list(marioAuth, Map.of("mechanicId", olga.getId().toString())).andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(0))
				.andExpect(jsonPath("$.totalElements").value(0))
				.andExpect(jsonPath("$.totalPages").value(0));
		assertThat(idsOf(marioAuth, Map.of("customerId", bob.getId().toString()))).isEmpty();
		assertThat(idsOf(marioAuth, Map.of("vehicleId", carB.getId().toString()))).isEmpty();
		assertThat(idsOf(marioAuth, Map.of("status", "READY"))).isEmpty();
		assertThat(idsOf(marioAuth, Map.of("mechanicId", mario.getId().toString()))).containsExactly(id(o2), id(o1));
		assertThat(idsOf(marioAuth, Map.of("mechanicId", mario.getId().toString(), "status", "IN_PROGRESS")))
				.containsExactly(id(o2));
	}

	@Test
	void doesNotShowAMechanicAnUnassignedOrderNorOneThatMovedToAnotherMechanic() throws Exception {
		o2.setMechanic(olga);
		orders.saveAndFlush(o2);

		assertThat(idsOf(marioAuth, Map.of())).containsExactly(id(o1));
		assertThat(idsOf(olgaAuth, Map.of())).containsExactly(id(o3), id(o2));
		assertThat(idsOf(marioAuth, Map.of("status", "APPOINTMENT"))).containsExactly(id(o1));
	}

	@Test
	void showsACustomerOnlyTheOrdersPlacedUnderThemInTheVariantWithoutDiagnosticNotes() throws Exception {
		MvcResult result = list(aliceAuth, Map.of()).andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(2))
				.andReturn();

		String raw = result.getResponse().getContentAsString();
		JsonNode body = parse(result);
		assertThat(ids(body)).containsExactly(id(o2), id(o1));
		assertThat(raw).doesNotContain("diagnosticNotes").doesNotContain(NOTE);
		JsonNode first = body.get("content").get(0);
		assertThat(first.has("mechanic")).isFalse();
		assertThat(first.get("mechanicName").asString()).isEqualTo("Mario Mechanic");
		assertThat(first.get("customer").has("phone")).isFalse();
		assertThat(idsOf(bobAuth, Map.of())).containsExactly(id(o4), id(o3));
	}

	@Test
	void givesACustomerAnEmptyPageWhenTheyAskForAnotherCustomersOrdersOrVehicle() throws Exception {
		assertThat(idsOf(aliceAuth, Map.of("customerId", bob.getId().toString()))).isEmpty();
		assertThat(idsOf(aliceAuth, Map.of("vehicleId", carB.getId().toString()))).isEmpty();
		assertThat(idsOf(aliceAuth, Map.of("mechanicId", olga.getId().toString()))).isEmpty();
		assertThat(idsOf(aliceAuth, Map.of("customerId", alice.getId().toString()))).containsExactly(id(o2), id(o1));
		assertThat(idsOf(aliceAuth, Map.of("vehicleId", carA.getId().toString(), "status", "APPOINTMENT")))
				.containsExactly(id(o1));
	}

	@Test
	void keysCustomerVisibilityOnTheOrdersCustomerEvenWhenTheVehicleChangedOwner() throws Exception {
		transferCarAToBob();

		assertThat(idsOf(aliceAuth, Map.of())).containsExactly(id(o2), id(o1));
		assertThat(idsOf(bobAuth, Map.of())).containsExactly(id(o4), id(o3));
		assertThat(idsOf(bobAuth, Map.of("vehicleId", carA.getId().toString()))).isEmpty();
	}

	@Test
	void givesAnEmptyPageToAMechanicOrCustomerWhoseTokenCarriesNoId() throws Exception {
		String mechanicWithoutEmployee = token("ghost-mechanic", Role.MECHANIC, null, null);
		String customerWithoutCustomer = token("ghost-customer", Role.CUSTOMER, null, null);

		list(mechanicWithoutEmployee, Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
		list(customerWithoutCustomer, Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
	}

	// the list: paging, sorting and validation

	@Test
	void pagesTheListWithCorrectMetadata() throws Exception {
		MvcResult second = list(adminAuth, Map.of("page", "1", "size", "3")).andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(1))
				.andExpect(jsonPath("$.size").value(3))
				.andExpect(jsonPath("$.totalElements").value(4))
				.andExpect(jsonPath("$.totalPages").value(2))
				.andReturn();

		assertThat(ids(parse(second))).containsExactly(id(o1));
		assertThat(ids(parse(list(adminAuth, Map.of("page", "0", "size", "3")).andReturn()))).containsExactly(id(o4), id(o3),
				id(o2));
		list(adminAuth, Map.of("page", "5")).andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(0))
				.andExpect(jsonPath("$.totalElements").value(4));
	}

	@Test
	void clampsAnOversizedPageAndAppliesTheDefaultSize() throws Exception {
		list(adminAuth, Map.of("size", "1000")).andExpect(status().isOk()).andExpect(jsonPath("$.size").value(100));
		list(adminAuth, Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.size").value(20));
	}

	@Test
	void sortsByTheWhitelistedFields() throws Exception {
		orders.findById(id(o2)).orElseThrow().setTotal(new java.math.BigDecimal("30.00"));
		orders.findById(id(o3)).orElseThrow().setTotal(new java.math.BigDecimal("10.00"));
		orders.findById(id(o1)).orElseThrow().setTotal(new java.math.BigDecimal("20.00"));
		orders.flush();

		assertThat(idsOf(adminAuth, Map.of("sort", "intakeDate"))).containsExactly(id(o1), id(o2), id(o3), id(o4));
		assertThat(idsOf(adminAuth, Map.of("sort", "total,desc"))).containsExactly(id(o2), id(o1), id(o3), id(o4));
		assertThat(idsOf(adminAuth, Map.of("sort", "total,asc"))).containsExactly(id(o4), id(o3), id(o1), id(o2));
		assertThat(idsOf(adminAuth, Map.of("sort", "status,asc"))).containsExactly(id(o1), id(o4), id(o2), id(o3));
		assertThat(idsOf(aliceAuth, Map.of("sort", "total,desc"))).containsExactly(id(o2), id(o1));
	}

	@ParameterizedTest(name = "rejects {0}={1} with 400")
	@MethodSource("invalidQueries")
	void rejectsInvalidFilterPagingAndSortParameters(String name, String value) throws Exception {
		for (String auth : new String[] {adminAuth, marioAuth, aliceAuth}) {
			list(auth, Map.of(name, value)).andExpect(status().isBadRequest())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
		}
	}

	static Stream<Arguments> invalidQueries() {
		return Stream.of(Arguments.of("status", "NOT_A_STATUS"), Arguments.of("status", "in_progress"),
				Arguments.of("from", "yesterday"), Arguments.of("from", "2026-12-16"),
				Arguments.of("to", "2026-13-40T10:00:00Z"), Arguments.of("mechanicId", "0"),
				Arguments.of("mechanicId", "-1"), Arguments.of("mechanicId", "abc"), Arguments.of("vehicleId", "0"),
				Arguments.of("vehicleId", "1.5"), Arguments.of("customerId", "-7"),
				Arguments.of("customerId", "99999999999999999999"), Arguments.of("page", "-1"),
				Arguments.of("page", "x"), Arguments.of("size", "0"), Arguments.of("size", "-5"),
				Arguments.of("sort", "diagnosticNotes"), Arguments.of("sort", "customer.phone"),
				Arguments.of("sort", "total,sideways"), Arguments.of("sort", "total,asc,extra"));
	}

	@Test
	void rejectsAFromAfterTheToAndNamesTheField() throws Exception {
		list(adminAuth, Map.of("from", D3.toString(), "to", D2.toString())).andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors[0].field").value("from"));
		list(adminAuth, Map.of("from", D2.toString(), "to", D2.toString())).andExpect(status().isOk());
	}

	@Test
	void doesNotLetAnInvalidFilterOfAnotherRoleWidenTheScope() throws Exception {
		list(marioAuth, Map.of("mechanicId", "0")).andExpect(status().isBadRequest());
		list(aliceAuth, Map.of("customerId", "-1")).andExpect(status().isBadRequest());
	}

	@Test
	void answers401WithoutATokenOnTheThreeEndpoints() throws Exception {
		for (String path : new String[] {LIST, "/api/customers/" + alice.getId() + "/work-orders",
				"/api/vehicles/" + carA.getId() + "/work-orders"}) {
			mockMvc.perform(get(path)).andExpect(status().isUnauthorized())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "unauthenticated"));
		}
	}

	// soft-deleted customer and vehicle (AC-6)

	@Test
	void keepsTheOrdersInTheListAndTheHistoriesForAnAdminAfterTheVehicleAndTheCustomerAreSoftDeleted() throws Exception {
		mockMvc.perform(delete("/api/customers/{id}", alice.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		assertThat(customers.findById(alice.getId()).orElseThrow().isDeleted()).isTrue();
		assertThat(vehicles.findById(carA.getId()).orElseThrow().isDeleted()).isTrue();

		mockMvc.perform(get("/api/work-orders/{id}", id(o2)).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customer.deleted").value(true))
				.andExpect(jsonPath("$.vehicle.deleted").value(true));
		assertThat(idsOf(adminAuth, Map.of())).containsExactly(id(o4), id(o3), id(o2), id(o1));
		JsonNode customerHistory = parse(history("/api/customers/" + alice.getId() + "/work-orders", adminAuth, Map.of())
				.andExpect(status().isOk()).andReturn());
		assertThat(ids(customerHistory)).containsExactly(id(o2), id(o1));
		assertThat(customerHistory.get("content").get(0).get("customer").get("deleted").asBoolean()).isTrue();
		JsonNode vehicleHistory = parse(history("/api/vehicles/" + carA.getId() + "/work-orders", adminAuth, Map.of())
				.andExpect(status().isOk()).andReturn());
		assertThat(ids(vehicleHistory)).containsExactly(id(o2), id(o1));
		assertThat(vehicleHistory.get("content").get(0).get("vehicle").get("deleted").asBoolean()).isTrue();
		assertThat(idsOf(marioAuth, Map.of())).containsExactly(id(o2), id(o1));
	}

	@Test
	void keepsTheOrdersOfACustomerWhoseOnlyTheVehicleIsDeleted() throws Exception {
		mockMvc.perform(delete("/api/vehicles/{id}", carB.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		assertThat(ids(parse(history("/api/vehicles/" + carB.getId() + "/work-orders", adminAuth, Map.of())
				.andExpect(status().isOk()).andReturn()))).containsExactly(id(o4), id(o3));
		assertThat(ids(parse(history("/api/customers/" + bob.getId() + "/work-orders", bobAuth, Map.of())
				.andExpect(status().isOk()).andReturn()))).containsExactly(id(o4), id(o3));
		assertThat(idsOf(bobAuth, Map.of())).containsExactly(id(o4), id(o3));
		// A customer reads the vehicle history only of a live vehicle they own, as for the vehicle itself.
		history("/api/vehicles/" + carB.getId() + "/work-orders", bobAuth, Map.of()).andExpect(status().isForbidden());
	}

	// ownership transfer

	@Test
	void keepsAPreviousOwnersOrdersOutOfTheNewOwnersViewAndLeavesThemToTheVehicleHistoryOfAnAdmin() throws Exception {
		transferCarAToBob();

		// The new owner: an empty vehicle history, and the list contains only their own orders.
		history("/api/vehicles/" + carA.getId() + "/work-orders", bobAuth, Map.of()).andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(0))
				.andExpect(jsonPath("$.totalElements").value(0));
		assertThat(idsOf(bobAuth, Map.of())).doesNotContain(id(o1), id(o2)).containsExactly(id(o4), id(o3));
		mockMvc.perform(get("/api/work-orders/{id}", id(o1)).header("Authorization", bobAuth))
				.andExpect(status().isForbidden());

		// The previous owner: still lists and reads their own orders, but not the vehicle's history.
		assertThat(idsOf(aliceAuth, Map.of())).containsExactly(id(o2), id(o1));
		mockMvc.perform(get("/api/work-orders/{id}", id(o1)).header("Authorization", aliceAuth))
				.andExpect(status().isOk());
		history("/api/vehicles/" + carA.getId() + "/work-orders", aliceAuth, Map.of()).andExpect(status().isForbidden());
		assertThat(ids(parse(history("/api/customers/" + alice.getId() + "/work-orders", aliceAuth, Map.of())
				.andExpect(status().isOk()).andReturn()))).containsExactly(id(o2), id(o1));

		// ADMIN: the order shows in the vehicle's history with customer A.
		JsonNode adminHistory = parse(history("/api/vehicles/" + carA.getId() + "/work-orders", adminAuth, Map.of())
				.andExpect(status().isOk()).andReturn());
		assertThat(ids(adminHistory)).containsExactly(id(o2), id(o1));
		assertThat(adminHistory.get("content").get(0).get("customer").get("id").asLong()).isEqualTo(alice.getId());
		assertThat(adminHistory.get("content").get(1).get("customer").get("fullName").asString()).isEqualTo("Alice Example");
	}

	@Test
	void showsAnAdminEveryOwnersOrdersOfAVehicleAndANewOwnerOnlyTheirOwnOnceTheyHaveSome() throws Exception {
		transferCarAToBob();
		WorkOrder underBob = order(bob, carA, olga, WorkOrderStatus.WORK_ORDER, D4.plusSeconds(60));

		assertThat(ids(parse(history("/api/vehicles/" + carA.getId() + "/work-orders", adminAuth, Map.of())
				.andExpect(status().isOk()).andReturn()))).containsExactly(id(underBob), id(o2), id(o1));
		assertThat(ids(parse(history("/api/vehicles/" + carA.getId() + "/work-orders", bobAuth, Map.of())
				.andExpect(status().isOk()).andReturn()))).containsExactly(id(underBob));
	}

	// customer history

	@Test
	void listsTheCustomerHistoryNewestFirstForAnAdminAndForTheCustomerThemselves() throws Exception {
		for (String auth : new String[] {adminAuth, aliceAuth}) {
			history("/api/customers/" + alice.getId() + "/work-orders", auth, Map.of()).andExpect(status().isOk())
					.andExpect(jsonPath("$.totalElements").value(2))
					.andExpect(jsonPath("$.content[0].id").value(id(o2)))
					.andExpect(jsonPath("$.content[1].id").value(id(o1)));
		}
		MvcResult own = history("/api/customers/" + alice.getId() + "/work-orders", aliceAuth, Map.of()).andReturn();
		assertThat(own.getResponse().getContentAsString()).doesNotContain("diagnosticNotes").doesNotContain(NOTE);
		MvcResult adminView = history("/api/customers/" + alice.getId() + "/work-orders", adminAuth, Map.of()).andReturn();
		assertThat(parse(adminView).get("content").get(0).get("diagnosticNotes").asString()).isEqualTo(NOTE);
	}

	@Test
	void pagesAndSortsTheCustomerAndVehicleHistories() throws Exception {
		for (String path : new String[] {"/api/customers/" + bob.getId() + "/work-orders",
				"/api/vehicles/" + carB.getId() + "/work-orders"}) {
			MvcResult first = history(path, adminAuth, Map.of("page", "0", "size", "1")).andExpect(status().isOk())
					.andExpect(jsonPath("$.page").value(0))
					.andExpect(jsonPath("$.size").value(1))
					.andExpect(jsonPath("$.totalElements").value(2))
					.andExpect(jsonPath("$.totalPages").value(2))
					.andReturn();
			assertThat(ids(parse(first))).containsExactly(id(o4));
			assertThat(ids(parse(history(path, adminAuth, Map.of("page", "1", "size", "1")).andReturn())))
					.containsExactly(id(o3));
			assertThat(ids(parse(history(path, adminAuth, Map.of("sort", "intakeDate,asc")).andReturn())))
					.containsExactly(id(o3), id(o4));
			history(path, adminAuth, Map.of("size", "500")).andExpect(jsonPath("$.size").value(100));
			history(path, adminAuth, Map.of("size", "0")).andExpect(status().isBadRequest());
			history(path, adminAuth, Map.of("sort", "customerId")).andExpect(status().isBadRequest());
			history(path, adminAuth, Map.of("page", "-1")).andExpect(status().isBadRequest());
		}
	}

	@Test
	void refusesAnotherCustomersHistoryAndAMechanicsAndGivesAnUnknownIdTheSameAnswerToACustomer() throws Exception {
		String path = "/api/customers/" + alice.getId() + "/work-orders";

		JsonNode otherCustomer = parse(history(path, bobAuth, Map.of()).andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied")).andReturn());
		JsonNode unknown = parse(history("/api/customers/999999/work-orders", bobAuth, Map.of())
				.andExpect(status().isForbidden()).andReturn());
		history(path, marioAuth, Map.of()).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
		history("/api/customers/" + bob.getId() + "/work-orders", marioAuth, Map.of()).andExpect(status().isForbidden());

		assertThat(unknown.get("type")).isEqualTo(otherCustomer.get("type"));
		assertThat(unknown.get("title")).isEqualTo(otherCustomer.get("title"));
		assertThat(unknown.get("detail")).isEqualTo(otherCustomer.get("detail"));
	}

	@Test
	void answers404ForAnUnknownCustomerAndVehicleToAnAdmin() throws Exception {
		history("/api/customers/999999/work-orders", adminAuth, Map.of()).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
		history("/api/vehicles/999999/work-orders", adminAuth, Map.of()).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
	}

	@Test
	void givesACustomerWithNoOrdersAnEmptyHistory() throws Exception {
		Customer carol = customers.save(TestData.customer().fullName("Carol New").phone("+34600555666").build());
		String carolAuth = token("carol", Role.CUSTOMER, null, carol.getId());

		history("/api/customers/" + carol.getId() + "/work-orders", carolAuth, Map.of()).andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(0))
				.andExpect(jsonPath("$.totalElements").value(0));
		history("/api/customers/" + carol.getId() + "/work-orders", adminAuth, Map.of()).andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(0));
	}

	// vehicle history

	@Test
	void listsTheVehicleHistoryNewestFirstForAnAdminAndForItsCurrentOwner() throws Exception {
		for (String auth : new String[] {adminAuth, aliceAuth}) {
			history("/api/vehicles/" + carA.getId() + "/work-orders", auth, Map.of()).andExpect(status().isOk())
					.andExpect(jsonPath("$.totalElements").value(2))
					.andExpect(jsonPath("$.content[0].id").value(id(o2)))
					.andExpect(jsonPath("$.content[1].id").value(id(o1)))
					.andExpect(jsonPath("$.content[0].customer.id").value(alice.getId()));
		}
		MvcResult own = history("/api/vehicles/" + carA.getId() + "/work-orders", aliceAuth, Map.of()).andReturn();
		assertThat(own.getResponse().getContentAsString()).doesNotContain("diagnosticNotes").doesNotContain(NOTE);
	}

	@Test
	void refusesTheVehicleHistoryToAMechanicToAnotherCustomerAndToACustomerForAnUnknownVehicle() throws Exception {
		String path = "/api/vehicles/" + carA.getId() + "/work-orders";

		JsonNode otherCustomer = parse(history(path, bobAuth, Map.of()).andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied")).andReturn());
		JsonNode unknown = parse(history("/api/vehicles/999999/work-orders", bobAuth, Map.of())
				.andExpect(status().isForbidden()).andReturn());
		history(path, marioAuth, Map.of()).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));

		assertThat(unknown.get("type")).isEqualTo(otherCustomer.get("type"));
		assertThat(unknown.get("detail")).isEqualTo(otherCustomer.get("detail"));
	}

	@ParameterizedTest(name = "{0} is rejected before any access check matters")
	@ValueSource(strings = {"/api/customers/abc/work-orders", "/api/vehicles/abc/work-orders"})
	void answers400ForANonNumericIdInTheHistoryPath(String path) throws Exception {
		history(path, adminAuth, Map.of()).andExpect(status().isBadRequest());
	}

	// statements per request

	@Test
	void runsOneDataQueryAndOneCountQueryForAPageHoweverManyOrdersItHolds() throws Exception {
		for (int i = 0; i < 12; i++) {
			Customer customer = customers.save(TestData.customer().fullName("Customer " + i).phone("+3460099" + (1000 + i)).build());
			Vehicle vehicle = vehicles.save(TestData.vehicle(customer).vin(String.format("QTEST%012d", i)).build());
			Employee mechanic = employees.save(TestData.employee().fullName("Mechanic " + i).build());
			order(customer, vehicle, mechanic, WorkOrderStatus.WORK_ORDER, D1.plusSeconds(3600L * i));
		}
		entityManager.flush();
		entityManager.clear();
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		boolean wasEnabled = statistics.isStatisticsEnabled();
		statistics.setStatisticsEnabled(true);
		try {
			statistics.clear();
			MvcResult result = list(adminAuth, Map.of("size", "10")).andExpect(status().isOk())
					.andExpect(jsonPath("$.totalElements").value(16)).andReturn();

			assertThat(parse(result).get("content")).hasSize(10);
			assertThat(statistics.getPrepareStatementCount()).as("one data query plus one count query").isEqualTo(2);
		}
		finally {
			statistics.setStatisticsEnabled(wasEnabled);
		}
	}

	// contract

	@Test
	void documentsTheThreeEndpointsInTheOpenApiDescription() throws Exception {
		String docs = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString();

		JsonNode root = json.readTree(docs);
		JsonNode list = root.at("/paths/~1api~1work-orders/get");
		assertThat(list.isMissingNode()).isFalse();
		List<String> parameters = new ArrayList<>();
		list.get("parameters").forEach(parameter -> parameters.add(parameter.get("name").asString()));
		assertThat(parameters).containsExactlyInAnyOrder("status", "from", "to", "mechanicId", "vehicleId", "customerId",
				"page", "size", "sort");
		assertThat(root.at("/paths/~1api~1customers~1{id}~1work-orders/get").isMissingNode()).isFalse();
		assertThat(root.at("/paths/~1api~1vehicles~1{id}~1work-orders/get").isMissingNode()).isFalse();
	}

	// helpers

	private void transferCarAToBob() throws Exception {
		Map<String, Object> fields = new LinkedHashMap<>();
		fields.put("customerId", bob.getId());
		fields.put("make", carA.getMake());
		fields.put("model", carA.getModel());
		fields.put("modelYear", carA.getModelYear());
		fields.put("vin", carA.getVin());
		fields.put("licensePlate", carA.getLicensePlate());
		fields.put("mileage", carA.getMileage());
		fields.put("color", carA.getColor());
		mockMvc.perform(put("/api/vehicles/{id}", carA.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(fields)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customerId").value(bob.getId()));
	}

	private WorkOrder order(Customer customer, Vehicle vehicle, Employee mechanic, WorkOrderStatus status, Instant intake) {
		WorkOrder order = TestData.workOrder(customer, vehicle, adminEmployee);
		order.setMechanic(mechanic);
		order.setStatus(status);
		order.setIntakeDate(intake);
		return orders.saveAndFlush(order);
	}

	private ResultActions list(String auth, Map<String, String> params) throws Exception {
		return history(LIST, auth, params);
	}

	private ResultActions history(String path, String auth, Map<String, String> params) throws Exception {
		var request = get(path).header("Authorization", auth);
		params.forEach(request::param);
		return mockMvc.perform(request);
	}

	private List<Long> idsOf(String auth, Map<String, String> params) throws Exception {
		return ids(parse(list(auth, params).andExpect(status().isOk()).andReturn()));
	}

	private static List<Long> ids(JsonNode page) {
		List<Long> ids = new ArrayList<>();
		page.get("content").forEach(order -> ids.add(order.get("id").asLong()));
		return ids;
	}

	private static Long id(WorkOrder order) {
		return order.getId();
	}

	private JsonNode parse(MvcResult result) throws Exception {
		return json.readTree(result.getResponse().getContentAsString());
	}

	private String token(String username, Role role, Long employeeId, Long customerId) {
		AccountUserDetails details = new AccountUserDetails(username, "not-a-real-hash", 9000L + username.length(), role,
				employeeId, customerId, true);
		return "Bearer " + jwtService.issue(details).accessToken();
	}

}
