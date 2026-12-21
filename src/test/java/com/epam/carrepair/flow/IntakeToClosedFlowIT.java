package com.epam.carrepair.flow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.NullNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole life of work orders through the REST API only, with real logins for the three roles (AC-5, AC-6, ROLE-1 to
 * ROLE-3): the administrator sets up a mechanic, customers with logins, a vehicle and the price list; an order goes from
 * intake to Closed with the mechanic doing the work and the customer following it; the vehicle changes owner; a second
 * order is refunded and cancelled. After each order the audit log must hold exactly one entry per status change and per
 * amount change (total or payment), in order, with actor, time, old and new value.
 *
 * <p>The only row written without the API is the first administrator (what the bootstrap runner does on a real start).
 * The class is {@code @Transactional}, so everything is rolled back and nothing is committed.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class IntakeToClosedFlowIT {

	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String ADMIN_LOGIN = "flow-admin";
	private static final String PASSWORD = "flow-password-1";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JsonMapper json;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private UserAccountRepository accounts;

	private String admin;

	@BeforeEach
	void createTheFirstAdministratorAndSignIn() throws Exception {
		Employee adminEmployee = employees.save(TestData.employee().fullName("Flow Admin").role(Role.ADMIN).build());
		accounts.save(UserAccount.forEmployee(ADMIN_LOGIN, passwordEncoder.encode(PASSWORD), adminEmployee));
		admin = login(ADMIN_LOGIN, PASSWORD);
	}

	@Test
	void carriesAnOrderFromIntakeToClosedThenTransfersTheVehicleAndRefundsAndCancelsASecondOrder() throws Exception {
		// set-up by the administrator, all through the API
		long mechanicId = id(call(admin, post("/api/employees"), status().isCreated(), "fullName", "Flow Mechanic",
				"role", "MECHANIC", "hourlyRate", "25.00",
				"account", Map.of("username", "flow-mechanic", "password", PASSWORD)));
		long annId = id(call(admin, post("/api/customers"), status().isCreated(), "fullName", "Ann Flow", "phone",
				"+34 612 000 001", "email", "ann@example.com"));
		call(admin, post("/api/customers/{id}/account", annId), status().isCreated(), "username", "flow-ann", "password",
				PASSWORD);
		long benId = id(call(admin, post("/api/customers"), status().isCreated(), "fullName", "Ben Flow", "phone",
				"+34 612 000 002"));
		call(admin, post("/api/customers/{id}/account", benId), status().isCreated(), "username", "flow-ben", "password",
				PASSWORD);
		long vehicleId = id(call(admin, post("/api/vehicles"), status().isCreated(), "customerId", annId, "make", "Seat",
				"model", "Ibiza", "modelYear", 2019, "vin", "VSSZZZ6JZKR000001", "licensePlate", "1234 FLW", "mileage", 61000));
		long brakeJobId = id(call(admin, post("/api/services"), status().isCreated(), "code", "FLOW-BRAKE", "name",
				"Brake service", "standardHours", "1.50", "price", "89.90"));
		long padId = id(call(admin, post("/api/parts"), status().isCreated(), "sku", "FLOW-PAD", "name", "Brake pad",
				"purchasePrice", "10.00", "salePrice", "24.99"));

		String mechanic = login("flow-mechanic", PASSWORD);
		String ann = login("flow-ann", PASSWORD);
		String ben = login("flow-ben", PASSWORD);

		// intake: appointment, then opened with a complaint and the assigned mechanic
		long first = id(call(admin, post("/api/work-orders"), status().isCreated(), "customerId", annId, "vehicleId",
				vehicleId, "complaint", "Brakes squeal", "mechanicId", mechanicId));
		transition(admin, first, "WORK_ORDER", null);

		// repair: the mechanic works on it, the total follows the lines
		transition(mechanic, first, "IN_PROGRESS", null);
		JsonNode afterService = call(mechanic, post("/api/work-orders/{id}/line-items", first), status().isCreated(),
				"serviceId", brakeJobId);
		assertThat(afterService.get("total").decimalValue()).isEqualByComparingTo("89.90");
		JsonNode afterParts = call(mechanic, post("/api/work-orders/{id}/line-items", first), status().isCreated(),
				"partId", padId, "quantity", "2");
		assertThat(afterParts.get("total").decimalValue()).isEqualByComparingTo("139.88");
		long padLine = afterParts.get("lineItems").get(1).get("id").asLong();
		call(mechanic, put("/api/work-orders/{id}/diagnostic-notes", first), status().isOk(), "notes", "Front pads worn");
		transition(mechanic, first, "ON_HOLD", "Waiting for pads");
		transition(mechanic, first, "IN_PROGRESS", null);
		JsonNode afterUpdate = call(mechanic, put("/api/work-orders/{id}/line-items/{lineId}", first, padLine),
				status().isOk(), "quantity", "1.50");
		assertThat(afterUpdate.get("total").decimalValue()).isEqualByComparingTo("127.39");
		transition(mechanic, first, "READY", null);

		// the customer follows the order: status, lines, total and balance, never the notes; no moves
		JsonNode seenByAnn = call(ann, get("/api/work-orders/{id}", first), status().isOk());
		assertThat(seenByAnn.get("status").asString()).isEqualTo("READY");
		assertThat(seenByAnn.get("total").decimalValue()).isEqualByComparingTo("127.39");
		assertThat(seenByAnn.get("outstandingBalance").decimalValue()).isEqualByComparingTo("127.39");
		assertThat(seenByAnn.get("lineItems")).hasSize(2);
		assertThat(seenByAnn.has("diagnosticNotes")).isFalse();
		assertThat(call(ann, get("/api/work-orders/{id}/allowed-transitions", first), status().isOk())).isEmpty();

		// settlement: Paid is refused until the balance is zero
		JsonNode refused = call(admin, post("/api/work-orders/{id}/transitions", first), status().isConflict(), "to",
				"PAID");
		assertThat(refused.get("type").asString()).isEqualTo(URN_PREFIX + "precondition-failed");
		long firstPayment = paymentId(call(admin, post("/api/work-orders/{id}/payments", first), status().isCreated(),
				"amount", "100.00"));
		JsonNode settled = call(admin, post("/api/work-orders/{id}/payments", first), status().isCreated(), "amount",
				"27.39");
		long secondPayment = paymentId(settled);
		assertThat(settled.get("order").get("outstandingBalance").decimalValue()).isEqualByComparingTo("0.00");
		transition(admin, first, "PAID", null);
		transition(admin, first, "CLOSED", null);

		JsonNode closed = call(ann, get("/api/work-orders/{id}", first), status().isOk());
		assertThat(closed.get("status").asString()).isEqualTo("CLOSED");
		assertThat(call(ann, get("/api/work-orders/{id}/payments", first), status().isOk()).get("totalElements").asLong())
				.isEqualTo(2);

		assertThat(auditTrail(first)).containsExactly(
				entry("STATUS_CHANGE", "APPOINTMENT", "WORK_ORDER", ADMIN_LOGIN),
				entry("STATUS_CHANGE", "WORK_ORDER", "IN_PROGRESS", "flow-mechanic"),
				entry("TOTAL_CHANGE", "0.00", "89.90", "flow-mechanic"),
				entry("TOTAL_CHANGE", "89.90", "139.88", "flow-mechanic"),
				entry("STATUS_CHANGE", "IN_PROGRESS", "ON_HOLD", "flow-mechanic"),
				entry("STATUS_CHANGE", "ON_HOLD", "IN_PROGRESS", "flow-mechanic"),
				entry("TOTAL_CHANGE", "139.88", "127.39", "flow-mechanic"),
				entry("STATUS_CHANGE", "IN_PROGRESS", "READY", "flow-mechanic"),
				entry("PAYMENT_RECORDED", null, "payment=" + firstPayment + " amount=100.00", ADMIN_LOGIN),
				entry("PAYMENT_RECORDED", null, "payment=" + secondPayment + " amount=27.39", ADMIN_LOGIN),
				entry("STATUS_CHANGE", "READY", "PAID", ADMIN_LOGIN),
				entry("STATUS_CHANGE", "PAID", "CLOSED", ADMIN_LOGIN));
		assertThat(auditReasons(first)).containsExactly("Waiting for pads");

		// ownership transfer: Ann keeps her order but loses the car; Ben gets the car but not Ann's history
		call(admin, put("/api/vehicles/{id}", vehicleId), status().isOk(), "customerId", benId, "make", "Seat", "model",
				"Ibiza", "modelYear", 2019, "vin", "VSSZZZ6JZKR000001", "licensePlate", "1234 FLW", "mileage", 61500);
		call(ann, get("/api/work-orders/{id}", first), status().isOk());
		assertThat(ids(call(ann, get("/api/work-orders"), status().isOk()))).containsExactly(first);
		call(ann, get("/api/vehicles/{id}", vehicleId), status().isForbidden());
		call(ben, get("/api/vehicles/{id}", vehicleId), status().isOk());
		call(ben, get("/api/work-orders/{id}", first), status().isForbidden());
		assertThat(ids(call(ben, get("/api/work-orders"), status().isOk()))).isEmpty();
		assertThat(ids(call(ben, get("/api/vehicles/{id}/work-orders", vehicleId), status().isOk()))).isEmpty();

		// a second order for Ben: paid in Ready, then cancellation is refused while the payment exists
		long second = id(call(admin, post("/api/work-orders"), status().isCreated(), "customerId", benId, "vehicleId",
				vehicleId, "complaint", "Check engine light", "mechanicId", mechanicId));
		transition(admin, second, "WORK_ORDER", null);
		transition(mechanic, second, "IN_PROGRESS", null);
		call(mechanic, post("/api/work-orders/{id}/line-items", second), status().isCreated(), "serviceId", brakeJobId);
		transition(mechanic, second, "READY", null);
		long deposit = paymentId(call(admin, post("/api/work-orders/{id}/payments", second), status().isCreated(),
				"amount", "50.00"));
		transition(admin, second, "IN_PROGRESS", "Customer cancels the repair");
		transition(admin, second, "WORK_ORDER", "Customer cancels the repair");
		JsonNode cancelRefused = call(admin, post("/api/work-orders/{id}/transitions", second), status().isConflict(),
				"to", "CANCELLED", "reason", "Customer cancels the repair");
		assertThat(cancelRefused.get("type").asString()).isEqualTo(URN_PREFIX + "precondition-failed");

		// the refund path: back to Ready, remove the payment with a reason, roll back step by step, cancel
		transition(admin, second, "IN_PROGRESS", null);
		transition(admin, second, "READY", null);
		JsonNode refunded = call(admin, delete("/api/work-orders/{id}/payments/{paymentId}", second, deposit)
				.param("reason", "Refunded in cash"), status().isOk());
		assertThat(refunded.get("order").get("outstandingBalance").decimalValue()).isEqualByComparingTo("89.90");
		transition(admin, second, "IN_PROGRESS", "Refunded, undoing the repair");
		transition(admin, second, "WORK_ORDER", "Refunded, undoing the repair");
		transition(admin, second, "CANCELLED", "Customer cancels the repair");

		JsonNode cancelled = call(ben, get("/api/work-orders/{id}", second), status().isOk());
		assertThat(cancelled.get("status").asString()).isEqualTo("CANCELLED");
		assertThat(call(ben, get("/api/work-orders/{id}/payments", second), status().isOk()).get("totalElements").asLong())
				.isZero();
		assertThat(ids(call(ben, get("/api/vehicles/{id}/work-orders", vehicleId), status().isOk())))
				.containsExactly(second);

		assertThat(auditTrail(second)).containsExactly(
				entry("STATUS_CHANGE", "APPOINTMENT", "WORK_ORDER", ADMIN_LOGIN),
				entry("STATUS_CHANGE", "WORK_ORDER", "IN_PROGRESS", "flow-mechanic"),
				entry("TOTAL_CHANGE", "0.00", "89.90", "flow-mechanic"),
				entry("STATUS_CHANGE", "IN_PROGRESS", "READY", "flow-mechanic"),
				entry("PAYMENT_RECORDED", null, "payment=" + deposit + " amount=50.00", ADMIN_LOGIN),
				entry("STATUS_ROLLBACK", "READY", "IN_PROGRESS", ADMIN_LOGIN),
				entry("STATUS_ROLLBACK", "IN_PROGRESS", "WORK_ORDER", ADMIN_LOGIN),
				entry("STATUS_CHANGE", "WORK_ORDER", "IN_PROGRESS", ADMIN_LOGIN),
				entry("STATUS_CHANGE", "IN_PROGRESS", "READY", ADMIN_LOGIN),
				entry("PAYMENT_DELETED", "payment=" + deposit + " amount=50.00", null, ADMIN_LOGIN),
				entry("STATUS_ROLLBACK", "READY", "IN_PROGRESS", ADMIN_LOGIN),
				entry("STATUS_ROLLBACK", "IN_PROGRESS", "WORK_ORDER", ADMIN_LOGIN),
				entry("STATUS_CANCEL", "WORK_ORDER", "CANCELLED", ADMIN_LOGIN));
		assertThat(auditReasons(second)).containsExactly("Customer cancels the repair", "Customer cancels the repair",
				"Refunded in cash", "Refunded, undoing the repair", "Refunded, undoing the repair",
				"Customer cancels the repair");
	}

	@Test
	void hidesSoftDeletedCustomersAndVehiclesFromListsAndSearchButKeepsTheirOrdersReadable() throws Exception {
		long gone = id(call(admin, post("/api/customers"), status().isCreated(), "fullName", "Gina Gone", "phone",
				"+34 613 000 001"));
		call(admin, post("/api/customers/{id}/account", gone), status().isCreated(), "username", "flow-gina", "password",
				PASSWORD);
		long goneCar = id(call(admin, post("/api/vehicles"), status().isCreated(), "customerId", gone, "make", "Fiat",
				"model", "Panda", "vin", "ZFA31200000000001", "licensePlate", "GONE-01", "mileage", 1000));
		long stays = id(call(admin, post("/api/customers"), status().isCreated(), "fullName", "Gina Stays", "phone",
				"+34 613 000 002"));
		long scrapped = id(call(admin, post("/api/vehicles"), status().isCreated(), "customerId", stays, "make", "Fiat",
				"model", "Uno", "vin", "ZFA14600000000002", "licensePlate", "GONE-02", "mileage", 2000));
		long keptCar = id(call(admin, post("/api/vehicles"), status().isCreated(), "customerId", stays, "make", "Fiat",
				"model", "Tipo", "vin", "ZFA35600000000003", "licensePlate", "KEEP-03", "mileage", 3000));
		long goneOrder = id(call(admin, post("/api/work-orders"), status().isCreated(), "customerId", gone, "vehicleId",
				goneCar, "complaint", "Oil leak"));
		long scrappedOrder = id(call(admin, post("/api/work-orders"), status().isCreated(), "customerId", stays,
				"vehicleId", scrapped, "complaint", "Clutch"));

		call(admin, delete("/api/customers/{id}", gone), status().isNoContent());
		call(admin, delete("/api/vehicles/{id}", scrapped), status().isNoContent());

		// gone from the default lists and from search
		assertThat(ids(call(admin, get("/api/customers").param("size", "100"), status().isOk()))).contains(stays)
				.doesNotContain(gone);
		assertThat(ids(call(admin, get("/api/vehicles").param("size", "100"), status().isOk()))).contains(keptCar)
				.doesNotContain(goneCar, scrapped);
		assertThat(ids(call(admin, get("/api/vehicles").param("customerId", String.valueOf(stays)), status().isOk())))
				.containsExactly(keptCar);
		for (String text : List.of("Gina", "+3461300", "ZFA", "GONE")) {
			JsonNode found = call(admin, get("/api/search").param("q", text), status().isOk());
			assertThat(ids(found.get("customers"))).as("customers for %s", text).doesNotContain(gone);
			assertThat(ids(found.get("vehicles"))).as("vehicles for %s", text).doesNotContain(goneCar, scrapped);
		}
		assertThat(ids(call(admin, get("/api/search").param("q", "Gina"), status().isOk()).get("customers")))
				.containsExactly(stays);
		assertThat(ids(call(admin, get("/api/search").param("q", "ZFA"), status().isOk()).get("vehicles")))
				.containsExactly(keptCar);

		// still readable by id and their orders stay in every view of the administrator
		assertThat(call(admin, get("/api/customers/{id}", gone), status().isOk()).get("deleted").asBoolean()).isTrue();
		assertThat(call(admin, get("/api/vehicles/{id}", goneCar), status().isOk()).get("deleted").asBoolean()).isTrue();
		JsonNode order = call(admin, get("/api/work-orders/{id}", goneOrder), status().isOk());
		assertThat(order.get("customer").get("deleted").asBoolean()).isTrue();
		assertThat(order.get("vehicle").get("deleted").asBoolean()).isTrue();
		assertThat(call(admin, get("/api/work-orders/{id}", scrappedOrder), status().isOk()).get("vehicle").get("deleted")
				.asBoolean()).isTrue();
		assertThat(ids(call(admin, get("/api/work-orders").param("size", "100"), status().isOk())))
				.contains(goneOrder, scrappedOrder);
		assertThat(ids(call(admin, get("/api/customers/{id}/work-orders", gone), status().isOk()))).containsExactly(goneOrder);
		assertThat(ids(call(admin, get("/api/vehicles/{id}/work-orders", goneCar), status().isOk())))
				.containsExactly(goneOrder);
		assertThat(ids(call(admin, get("/api/vehicles/{id}/work-orders", scrapped), status().isOk())))
				.containsExactly(scrappedOrder);

		// the deleted customer can no longer sign in
		mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
						.content(json.writeValueAsString(Map.of("username", "flow-gina", "password", PASSWORD))))
				.andExpect(status().isUnauthorized());
	}

	// helpers

	private String login(String username, String password) throws Exception {
		MvcResult result = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
						.content(json.writeValueAsString(Map.of("username", username, "password", password))))
				.andExpect(status().isOk())
				.andReturn();
		return "Bearer " + json.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
	}

	/** Sends the request with the caller's token and an optional JSON body of key/value pairs; returns the JSON answer. */
	private JsonNode call(String auth, MockHttpServletRequestBuilder request, ResultMatcher expected,
			Object... keysAndValues) throws Exception {
		request.header("Authorization", auth);
		if (keysAndValues.length > 0) {
			Map<String, Object> fields = new LinkedHashMap<>();
			for (int i = 0; i < keysAndValues.length; i += 2) {
				fields.put((String) keysAndValues[i], keysAndValues[i + 1]);
			}
			request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(fields));
		}
		MvcResult result = mockMvc.perform(request).andExpect(expected).andReturn();
		String body = result.getResponse().getContentAsString();
		return body.isEmpty() ? NullNode.getInstance() : json.readTree(body);
	}

	private void transition(String auth, long orderId, String to, String reason) throws Exception {
		JsonNode order = reason == null
				? call(auth, post("/api/work-orders/{id}/transitions", orderId), status().isOk(), "to", to)
				: call(auth, post("/api/work-orders/{id}/transitions", orderId), status().isOk(), "to", to, "reason", reason);
		assertThat(order.get("status").asString()).isEqualTo(to);
	}

	private static long id(JsonNode node) {
		return node.get("id").asLong();
	}

	private static long paymentId(JsonNode change) {
		return change.get("payment").get("id").asLong();
	}

	private static List<Long> ids(JsonNode page) {
		List<Long> ids = new ArrayList<>();
		for (JsonNode item : page.get("content")) {
			ids.add(item.get("id").asLong());
		}
		return ids;
	}

	private List<JsonNode> auditEntries(long orderId) throws Exception {
		JsonNode page = call(admin, get("/api/audit-log").param("entityType", "WORK_ORDER")
				.param("entityId", String.valueOf(orderId)).param("sort", "id,asc").param("size", "100"), status().isOk());
		List<JsonNode> entries = new ArrayList<>();
		page.get("content").forEach(entries::add);
		assertThat(entries).allSatisfy(entry -> {
			assertThat(entry.get("occurredAt").isNull()).isFalse();
			assertThat(entry.get("actorAccountId").isNull()).isFalse();
		});
		return entries;
	}

	private List<String> auditTrail(long orderId) throws Exception {
		return auditEntries(orderId).stream()
				.map(entry -> entry(entry.get("action").asString(), text(entry.get("oldValue")), text(entry.get("newValue")),
						entry.get("actorUsername").asString()))
				.toList();
	}

	private List<String> auditReasons(long orderId) throws Exception {
		return auditEntries(orderId).stream().map(entry -> text(entry.get("reason"))).filter(Objects::nonNull)
				.toList();
	}

	private static String entry(String action, String oldValue, String newValue, String actor) {
		return action + " " + oldValue + " -> " + newValue + " by " + actor;
	}

	private static String text(JsonNode value) {
		return value == null || value.isNull() ? null : value.asString();
	}

}
