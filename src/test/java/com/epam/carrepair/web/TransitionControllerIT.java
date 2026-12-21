package com.epam.carrepair.web;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.RepairServiceRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.security.AccountUserDetails;
import com.epam.carrepair.security.JwtService;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The transition and allowed-transitions endpoints through the real filter chain, method security, the access policy, the
 * state machine, the database and the audit log. Tokens come from {@link JwtService}; the administrator's login is a real
 * row (a payment records it), created inside the test transaction and rolled back with it, so nothing is committed and
 * {@code AdminBootstrapRunnerIT} is unaffected. The test and the requests share one persistence context: state a test
 * changes directly goes through the repositories. What only a commit shows (the version, the rollback with a failing
 * audit write, the race with a payment) is in {@code TransitionAtomicityIT} and {@code TransitionConcurrencyIT}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TransitionControllerIT {

	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String REASON = "Agreed with the customer";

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
	private UserAccountRepository accounts;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private WorkOrderRepository orders;
	@Autowired
	private PaymentRepository payments;
	@Autowired
	private RepairServiceRepository services;

	private final WorkOrderStateMachine machine = new WorkOrderStateMachine();

	private Employee adminEmployee;
	private UserAccount adminAccount;
	private Employee mario;
	private Employee olga;
	private Customer alice;
	private Customer bob;
	private Vehicle alicesCar;
	private RepairService oilChange;

	private String adminAuth;
	private String marioAuth;
	private String olgaAuth;
	private String aliceAuth;
	private String bobAuth;

	@BeforeEach
	void seedPeopleAndTokens() {
		adminEmployee = employees.save(TestData.employee().fullName("Ada Admin").role(Role.ADMIN).build());
		adminAccount = accounts.save(TestData.accountFor(adminEmployee, "tr-it-admin"));
		mario = employees.save(TestData.employee().fullName("Mario Mechanic").build());
		olga = employees.save(TestData.employee().fullName("Olga Other").build());
		alice = customers.save(TestData.customer().fullName("Alice Example").phone("+34600111222").build());
		bob = customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());
		alicesCar = vehicles.save(TestData.vehicle(alice).vin("JTDKN3DU0A0000001").licensePlate("ABC-1234").build());
		oilChange = services.save(TestData.repairService().code("TR-OIL").name("Oil change").price("50.00").build());

		adminAuth = token("tr-it-admin", adminAccount.getId(), Role.ADMIN, adminEmployee.getId(), null);
		marioAuth = token("mario", 9101L, Role.MECHANIC, mario.getId(), null);
		olgaAuth = token("olga", 9102L, Role.MECHANIC, olga.getId(), null);
		aliceAuth = token("alice", 9103L, Role.CUSTOMER, null, alice.getId());
		bobAuth = token("bob", 9104L, Role.CUSTOMER, null, bob.getId());
	}

	// the whole journey, AC-5

	@Test
	void carriesAnOrderFromAppointmentToClosedAndAuditsEveryStepWithActorAndTime() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/work-orders").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("customerId", alice.getId(), "vehicleId", alicesCar.getId(), "complaint", "Brakes squeal",
								"mechanicId", mario.getId()))))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("APPOINTMENT"))
				.andReturn();
		long id = parse(created).get("id").asLong();

		transition(adminAuth, id, "WORK_ORDER", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WORK_ORDER"))
				.andExpect(jsonPath("$.startedAt").value((Object) null));
		MvcResult started = transition(marioAuth, id, "IN_PROGRESS", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("IN_PROGRESS")).andReturn();
		assertThat(parse(started).get("startedAt").isNull()).as("started at is stamped").isFalse();
		String startedAt = parse(started).get("startedAt").asString();

		mockMvc.perform(post("/api/work-orders/{id}/line-items", id).header("Authorization", marioAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(Map.of("serviceId", oilChange.getId(), "quantity", 2))))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.total").value(100.00));
		transition(marioAuth, id, "ON_HOLD", "Waiting for the filter").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ON_HOLD"));
		MvcResult resumed = transition(marioAuth, id, "IN_PROGRESS", null).andExpect(status().isOk()).andReturn();
		assertThat(parse(resumed).get("startedAt").asString()).as("resuming keeps the first start").isEqualTo(startedAt);
		MvcResult ready = transition(marioAuth, id, "READY", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("READY")).andExpect(jsonPath("$.outstandingBalance").value(100.00)).andReturn();
		assertThat(parse(ready).get("readyAt").isNull()).as("ready at is stamped").isFalse();

		// frozen from Ready on (TR-6)
		mockMvc.perform(post("/api/work-orders/{id}/line-items", id).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(Map.of("serviceId", oilChange.getId(), "quantity", 1))))
				.andExpect(status().isConflict());

		pay(adminAuth, id, "60.00").andExpect(status().isCreated());
		transition(adminAuth, id, "PAID", null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "precondition-failed"));
		pay(adminAuth, id, "40.00").andExpect(status().isCreated()).andExpect(jsonPath("$.order.outstandingBalance").value(0.00));
		transition(adminAuth, id, "PAID", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"));
		transition(adminAuth, id, "CLOSED", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));

		JsonNode statusEntries = statusAuditEntries(id);
		List<String> steps = new ArrayList<>();
		for (JsonNode entry : statusEntries) {
			steps.add(entry.get("oldValue").asString() + ">" + entry.get("newValue").asString());
			assertThat(entry.get("action").asString()).isEqualTo("STATUS_CHANGE");
			assertThat(entry.get("occurredAt").isNull()).as("timestamp").isFalse();
			assertThat(entry.get("actorUsername").asString()).isNotBlank();
		}
		assertThat(steps).containsExactly("APPOINTMENT>WORK_ORDER", "WORK_ORDER>IN_PROGRESS", "IN_PROGRESS>ON_HOLD",
				"ON_HOLD>IN_PROGRESS", "IN_PROGRESS>READY", "READY>PAID", "PAID>CLOSED");
		assertThat(statusEntries.get(0).get("actorUsername").asString()).isEqualTo("tr-it-admin");
		assertThat(statusEntries.get(1).get("actorUsername").asString()).isEqualTo("mario");
		assertThat(statusEntries.get(2).get("reason").asString()).isEqualTo("Waiting for the filter");
		assertThat(statusEntries.get(3).get("reason").isNull()).isTrue();
		assertThat(statusEntries.get(5).get("actorUsername").asString()).isEqualTo("tr-it-admin");
	}

	@Test
	void keepsTheOrderReadableForTheOwnerCustomerAtEveryStepWithoutDiagnosticNotes() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "0.00");

		MvcResult result = transition(adminAuth, order.getId(), "IN_PROGRESS", null).andExpect(status().isOk()).andReturn();

		assertThat(parse(result).has("diagnosticNotes")).isTrue();
		MvcResult asCustomer = mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS")).andReturn();
		assertThat(parse(asCustomer).has("diagnosticNotes")).isFalse();
	}

	// the response and the time stamps

	@Test
	void answersWithTheOrderAfterTheMoveIncludingTheBalanceAndRollsTheTimeStampsBack() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "100.00");

		transition(marioAuth, order.getId(), "IN_PROGRESS", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.startedAt").isNotEmpty()).andExpect(jsonPath("$.readyAt").value((Object) null));
		transition(marioAuth, order.getId(), "READY", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.readyAt").isNotEmpty()).andExpect(jsonPath("$.outstandingBalance").value(100.00));
		transition(adminAuth, order.getId(), "IN_PROGRESS", REASON).andExpect(status().isOk())
				.andExpect(jsonPath("$.readyAt").value((Object) null)).andExpect(jsonPath("$.startedAt").isNotEmpty());
		transition(adminAuth, order.getId(), "WORK_ORDER", REASON).andExpect(status().isOk())
				.andExpect(jsonPath("$.startedAt").value((Object) null));
	}

	// rejections as problem+json

	@Test
	void rejectsSkippingAStatusWith409AndChangesNothing() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.APPOINTMENT, "0.00");

		transition(adminAuth, order.getId(), "IN_PROGRESS", null)
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "illegal-transition"));

		assertThat(storedStatus(order)).isEqualTo("APPOINTMENT");
		assertThat(auditCount(order)).isZero();
	}

	@Test
	void rejectsReadyToPaidWhileTheBalanceIsNotZero() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		seedPayment(order, "99.99");

		transition(adminAuth, order.getId(), "PAID", null)
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "precondition-failed"));

		assertThat(storedStatus(order)).isEqualTo("READY");
		assertThat(auditCount(order)).isZero();
	}

	@Test
	void rejectsReadyToPaidWhileTheOrderIsOverpaid() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		seedPayment(order, "100.01");

		transition(adminAuth, order.getId(), "PAID", null)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "precondition-failed"));

		assertThat(storedStatus(order)).isEqualTo("READY");
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"CLOSED", "CANCELLED"})
	void rejectsEveryMoveOutOfATerminalStatusWith409(WorkOrderStatus terminal) throws Exception {
		WorkOrder order = seedOrder(terminal, "0.00");

		for (WorkOrderStatus target : WorkOrderStatus.values()) {
			transition(adminAuth, order.getId(), target.name(), REASON)
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "illegal-transition"));
		}

		assertThat(storedStatus(order)).isEqualTo(terminal.name());
		assertThat(auditCount(order)).isZero();
	}

	@Test
	void rejectsCancellationWithoutAReasonWith400() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "0.00");

		for (String reason : new String[] {null, "", "   "}) {
			transition(adminAuth, order.getId(), "CANCELLED", reason)
					.andExpect(status().isBadRequest())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "missing-reason"));
		}

		assertThat(storedStatus(order)).isEqualTo("WORK_ORDER");
		assertThat(auditCount(order)).isZero();
	}

	@Test
	void rejectsARollbackWithoutAReasonWith400() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "0.00");

		transition(adminAuth, order.getId(), "IN_PROGRESS", null)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "missing-reason"));

		assertThat(storedStatus(order)).isEqualTo("READY");
	}

	@Test
	void refusesTheAssignedMechanicEveryEdgeThatIsNotTheirsWith403AndChangesNothing() throws Exception {
		for (String[] edge : new String[][] {
				{"APPOINTMENT", "WORK_ORDER"}, {"WORK_ORDER", "APPOINTMENT"}, {"WORK_ORDER", "CANCELLED"},
				{"IN_PROGRESS", "WORK_ORDER"}, {"READY", "PAID"}, {"READY", "IN_PROGRESS"}, {"PAID", "READY"}, {"PAID", "CLOSED"}}) {
			WorkOrder order = seedOrder(WorkOrderStatus.valueOf(edge[0]), "0.00");

			transition(marioAuth, order.getId(), edge[1], REASON)
					.andExpect(status().isForbidden())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "transition-forbidden"));

			assertThat(storedStatus(order)).as("%s -> %s", edge[0], edge[1]).isEqualTo(edge[0]);
			assertThat(auditCount(order)).isZero();
		}
	}

	@Test
	void givesAMechanicAnEdgeThatDoesNotExistA409NotA403() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "0.00");

		transition(marioAuth, order.getId(), "READY", null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "illegal-transition"));
	}

	@Test
	void refusesEveryCustomerEveryTransitionWith403EvenForTheirOwnOrder() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "0.00");

		for (String auth : new String[] {aliceAuth, bobAuth}) {
			for (WorkOrderStatus target : WorkOrderStatus.values()) {
				transition(auth, order.getId(), target.name(), REASON)
						.andExpect(status().isForbidden())
						.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
						.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
			}
		}

		assertThat(storedStatus(order)).isEqualTo("WORK_ORDER");
		assertThat(auditCount(order)).isZero();
	}

	@Test
	void refusesAMechanicOnAnotherMechanicsOrderAndAnUnknownOrderWithTheSame403() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "0.00");

		MvcResult other = transition(olgaAuth, order.getId(), "IN_PROGRESS", null).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied")).andReturn();
		MvcResult unknown = transition(olgaAuth, 987654L, "IN_PROGRESS", null).andExpect(status().isForbidden()).andReturn();

		JsonNode otherBody = parse(other);
		JsonNode unknownBody = parse(unknown);
		assertThat(unknownBody.get("type")).isEqualTo(otherBody.get("type"));
		assertThat(unknownBody.get("title")).isEqualTo(otherBody.get("title"));
		assertThat(unknownBody.get("detail")).isEqualTo(otherBody.get("detail"));
		assertThat(storedStatus(order)).isEqualTo("WORK_ORDER");
	}

	@Test
	void refusesAnUnassignedOrderToEveryMechanicAndAnswers404ToAnAdminForAnUnknownId() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "0.00");
		order.setMechanic(null);
		orders.saveAndFlush(order);

		transition(marioAuth, order.getId(), "IN_PROGRESS", null).andExpect(status().isForbidden());
		transition(adminAuth, 987654L, "IN_PROGRESS", null).andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	@Test
	void rejectsOpeningWithoutAnAssignedMechanicWith409() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.APPOINTMENT, "0.00");
		order.setMechanic(null);
		orders.saveAndFlush(order);

		transition(adminAuth, order.getId(), "WORK_ORDER", null)
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "precondition-failed"));

		assertThat(storedStatus(order)).isEqualTo("APPOINTMENT");
	}

	@Test
	void rejectsOpeningWithoutAComplaintAndWithADeactivatedMechanicWith409() throws Exception {
		WorkOrder withoutComplaint = seedOrder(WorkOrderStatus.APPOINTMENT, "0.00");
		withoutComplaint.setComplaint(null);
		orders.saveAndFlush(withoutComplaint);
		WorkOrder withRetiredMechanic = seedOrder(WorkOrderStatus.APPOINTMENT, "0.00");
		olga.setActive(false);
		employees.saveAndFlush(olga);
		withRetiredMechanic.setMechanic(olga);
		orders.saveAndFlush(withRetiredMechanic);

		transition(adminAuth, withoutComplaint.getId(), "WORK_ORDER", null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "precondition-failed"));
		transition(adminAuth, withRetiredMechanic.getId(), "WORK_ORDER", null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "precondition-failed"));

		assertThat(storedStatus(withoutComplaint)).isEqualTo("APPOINTMENT");
		assertThat(storedStatus(withRetiredMechanic)).isEqualTo("APPOINTMENT");
	}

	@Test
	void rejectsAMissingUnknownOrOverlongTargetWith400() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "0.00");

		mockMvc.perform(post("/api/work-orders/{id}/transitions", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("to"));
		mockMvc.perform(post("/api/work-orders/{id}/transitions", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"to\":\"FINISHED\"}"))
				.andExpect(status().isBadRequest());
		mockMvc.perform(post("/api/work-orders/{id}/transitions", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(""))
				.andExpect(status().isBadRequest());
		transition(adminAuth, order.getId(), "CANCELLED", "x".repeat(1001)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("reason"));
		transition(adminAuth, order.getId(), "CANCELLED", "x".repeat(1000)).andExpect(status().isOk());
	}

	@Test
	void answers401WithoutATokenOnBothEndpoints() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "0.00");

		mockMvc.perform(post("/api/work-orders/{id}/transitions", order.getId()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"to\":\"IN_PROGRESS\"}"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/work-orders/{id}/allowed-transitions", order.getId())).andExpect(status().isUnauthorized());
	}

	// F2: cancellation and the refund path

	@Test
	void refusesToCancelFromWorkOrderWhileAPaymentExistsAndKeepsThePayment() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "100.00");
		seedPayment(order, "100.00");

		transition(adminAuth, order.getId(), "CANCELLED", REASON)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "precondition-failed"));

		assertThat(storedStatus(order)).isEqualTo("WORK_ORDER");
		assertThat(payments.existsByWorkOrderId(order.getId())).isTrue();
		assertThat(auditCount(order)).isZero();
	}

	@Test
	void letsAnAdminRefundAndThenCancelByRollingBackStepByStepWithReasons() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long id = order.getId();
		pay(adminAuth, id, "100.00").andExpect(status().isCreated());
		long paymentId = payments.findAll().get(0).getId();

		// the money is on the order: rolling back keeps it, so the cancellation is still refused
		transition(adminAuth, id, "CANCELLED", REASON).andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "illegal-transition"));
		transition(adminAuth, id, "IN_PROGRESS", "Customer disputes the repair").andExpect(status().isOk());
		transition(adminAuth, id, "WORK_ORDER", "Start over").andExpect(status().isOk());
		transition(adminAuth, id, "CANCELLED", REASON).andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "precondition-failed"));
		assertThat(payments.existsByWorkOrderId(id)).as("rollbacks keep payments").isTrue();

		// the refund path: back to Ready, delete the payment with a reason, roll back, cancel
		transition(adminAuth, id, "IN_PROGRESS", null).andExpect(status().isOk());
		transition(adminAuth, id, "READY", null).andExpect(status().isOk());
		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", id, paymentId).header("Authorization", adminAuth)
				.param("reason", "Refunded in cash")).andExpect(status().isOk());
		transition(adminAuth, id, "IN_PROGRESS", "Refunded, nothing more to do").andExpect(status().isOk());
		transition(adminAuth, id, "WORK_ORDER", "Refunded, nothing more to do").andExpect(status().isOk());
		transition(adminAuth, id, "CANCELLED", "Customer withdrew").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"));

		assertThat(storedStatus(order)).isEqualTo("CANCELLED");
		List<String> trail = new ArrayList<>();
		for (JsonNode entry : allAuditEntries(id)) {
			trail.add(entry.get("action").asString());
		}
		assertThat(trail).containsExactly("PAYMENT_RECORDED", "STATUS_ROLLBACK", "STATUS_ROLLBACK", "STATUS_CHANGE",
				"STATUS_CHANGE", "PAYMENT_DELETED", "STATUS_ROLLBACK", "STATUS_ROLLBACK", "STATUS_CANCEL");
		JsonNode cancel = allAuditEntries(id).get(8);
		assertThat(cancel.get("oldValue").asString()).isEqualTo("WORK_ORDER");
		assertThat(cancel.get("newValue").asString()).isEqualTo("CANCELLED");
		assertThat(cancel.get("reason").asString()).isEqualTo("Customer withdrew");
		assertThat(allAuditEntries(id).get(1).get("reason").asString()).isEqualTo("Customer disputes the repair");
	}

	@Test
	void cancelsAnAppointmentWithAReasonAndAuditsItAsACancellation() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.APPOINTMENT, "0.00");

		transition(adminAuth, order.getId(), "CANCELLED", "  No show  ").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"));

		JsonNode entries = allAuditEntries(order.getId());
		assertThat(entries).hasSize(1);
		assertThat(entries.get(0).get("action").asString()).isEqualTo("STATUS_CANCEL");
		assertThat(entries.get(0).get("oldValue").asString()).isEqualTo("APPOINTMENT");
		assertThat(entries.get(0).get("newValue").asString()).isEqualTo("CANCELLED");
		assertThat(entries.get(0).get("reason").asString()).isEqualTo("No show");
	}

	// rollbacks, TR-6

	@Test
	void rollsReadyBackToInProgressWritesARollbackEntryAndMakesTheLinesEditableAgain() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.IN_PROGRESS, "0.00");
		long id = order.getId();
		addLine(adminAuth, id, 1).andExpect(status().isCreated()).andExpect(jsonPath("$.total").value(50.00));
		transition(adminAuth, id, "READY", null).andExpect(status().isOk());
		addLine(adminAuth, id, 1).andExpect(status().isConflict());

		transition(adminAuth, id, "IN_PROGRESS", "Part missing from the invoice").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("IN_PROGRESS"));
		addLine(adminAuth, id, 2).andExpect(status().isCreated()).andExpect(jsonPath("$.total").value(150.00));

		JsonNode entries = allAuditEntries(id);
		List<String> trail = new ArrayList<>();
		entries.forEach(entry -> trail.add(entry.get("action").asString()));
		assertThat(trail).containsExactly("TOTAL_CHANGE", "STATUS_CHANGE", "STATUS_ROLLBACK", "TOTAL_CHANGE");
		assertThat(entries.get(2).get("oldValue").asString()).isEqualTo("READY");
		assertThat(entries.get(2).get("newValue").asString()).isEqualTo("IN_PROGRESS");
		assertThat(entries.get(2).get("reason").asString()).isEqualTo("Part missing from the invoice");
		assertThat(entries.get(3).get("oldValue").asString()).isEqualTo("50.00");
		assertThat(entries.get(3).get("newValue").asString()).isEqualTo("150.00");
	}

	@Test
	void keepsThePaymentsWhenPaidIsRolledBackToReadyAndAllowsPaidAgainOnlyAtABalanceOfZero() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long id = order.getId();
		pay(adminAuth, id, "100.00").andExpect(status().isCreated());
		long paymentId = payments.findAll().get(0).getId();
		transition(adminAuth, id, "PAID", null).andExpect(status().isOk());

		transition(adminAuth, id, "READY", "Payment was entered on the wrong order").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("READY")).andExpect(jsonPath("$.outstandingBalance").value(0.00));
		assertThat(payments.existsByWorkOrderId(id)).as("the rollback keeps the payment").isTrue();

		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", id, paymentId).header("Authorization", adminAuth)
				.param("reason", "Entered twice")).andExpect(status().isOk());
		transition(adminAuth, id, "PAID", null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "precondition-failed"));
		pay(adminAuth, id, "100.00").andExpect(status().isCreated());
		transition(adminAuth, id, "PAID", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"));
	}

	@Test
	void reopensThePaymentWindowOnlyWhileTheOrderIsReady() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long id = order.getId();
		pay(adminAuth, id, "100.00").andExpect(status().isCreated());
		transition(adminAuth, id, "PAID", null).andExpect(status().isOk());
		pay(adminAuth, id, "1.00").andExpect(status().isConflict());

		transition(adminAuth, id, "READY", REASON).andExpect(status().isOk());
		mockMvc.perform(get("/api/work-orders/{id}/payments", id).header("Authorization", adminAuth)).andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1));
	}

	// allowed transitions

	@Test
	void listsForEveryStatusAndRoleExactlyTheTargetsOfTheStateMachine() throws Exception {
		for (WorkOrderStatus status : WorkOrderStatus.values()) {
			WorkOrder order = seedOrder(status, "0.00");
			for (Role role : Role.values()) {
				String auth = switch (role) {
					case ADMIN -> adminAuth;
					case MECHANIC -> marioAuth;
					case CUSTOMER -> aliceAuth;
				};
				MvcResult result = allowed(auth, order.getId()).andExpect(status().isOk())
						.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)).andReturn();

				Set<String> targets = new HashSet<>();
				parse(result).forEach(entry -> targets.add(entry.get("to").asString()));
				Set<String> expected = new HashSet<>();
				machine.allowedTransitions(status, role).forEach(target -> expected.add(target.name()));
				assertThat(targets).as("%s as %s", status, role).isEqualTo(expected);
			}
		}
	}

	@Test
	void describesEachEntryWithItsKindAndWhetherAReasonIsRequired() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "0.00");

		MvcResult result = allowed(adminAuth, order.getId()).andExpect(status().isOk()).andReturn();

		JsonNode entries = parse(result);
		assertThat(entries).hasSize(3);
		assertThat(entries.get(0).get("to").asString()).isEqualTo("IN_PROGRESS");
		assertThat(entries.get(0).get("kind").asString()).isEqualTo("FORWARD");
		assertThat(entries.get(0).get("requiresReason").asBoolean()).isFalse();
		assertThat(entries.get(0).get("blockedReason").isNull()).isTrue();
		assertThat(entries.get(1).get("to").asString()).isEqualTo("CANCELLED");
		assertThat(entries.get(1).get("kind").asString()).isEqualTo("CANCEL");
		assertThat(entries.get(1).get("requiresReason").asBoolean()).isTrue();
		assertThat(entries.get(2).get("to").asString()).isEqualTo("APPOINTMENT");
		assertThat(entries.get(2).get("kind").asString()).isEqualTo("ROLLBACK");
		assertThat(entries.get(2).get("requiresReason").asBoolean()).isTrue();
	}

	@Test
	void reportsABlockedReasonForPayWithABalanceAndClearsItOnceTheBalanceIsZero() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		seedPayment(order, "40.00");

		JsonNode unpaid = parse(allowed(adminAuth, order.getId()).andExpect(status().isOk()).andReturn());
		JsonNode toPaid = entryFor(unpaid, "PAID");
		assertThat(toPaid.get("blockedReason").asString()).containsIgnoringCase("balance");
		assertThat(entryFor(unpaid, "IN_PROGRESS").get("blockedReason").isNull()).isTrue();
		// and the move itself is refused for the same reason
		transition(adminAuth, order.getId(), "PAID", null).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(toPaid.get("blockedReason").asString()));

		seedPayment(order, "60.00");
		JsonNode paid = parse(allowed(adminAuth, order.getId()).andExpect(status().isOk()).andReturn());
		assertThat(entryFor(paid, "PAID").get("blockedReason").isNull()).isTrue();
	}

	@Test
	void reportsAnOverpaidOrderAsBlockedForPaid() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		seedPayment(order, "120.00");

		JsonNode entries = parse(allowed(adminAuth, order.getId()).andExpect(status().isOk()).andReturn());

		assertThat(entryFor(entries, "PAID").get("blockedReason").isNull()).isFalse();
	}

	@Test
	void reportsABlockedReasonForCancellationWhileAPaymentExists() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER, "100.00");
		seedPayment(order, "10.00");

		JsonNode entries = parse(allowed(adminAuth, order.getId()).andExpect(status().isOk()).andReturn());

		JsonNode cancel = entryFor(entries, "CANCELLED");
		assertThat(cancel.get("blockedReason").asString()).containsIgnoringCase("payments");
		assertThat(cancel.get("requiresReason").asBoolean()).isTrue();
		assertThat(entryFor(entries, "APPOINTMENT").get("blockedReason").isNull()).isTrue();
	}

	@Test
	void reportsABlockedReasonForOpeningWithoutAMechanic() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.APPOINTMENT, "0.00");
		order.setMechanic(null);
		orders.saveAndFlush(order);

		JsonNode entries = parse(allowed(adminAuth, order.getId()).andExpect(status().isOk()).andReturn());

		assertThat(entryFor(entries, "WORK_ORDER").get("blockedReason").asString()).containsIgnoringCase("mechanic");
		assertThat(entryFor(entries, "CANCELLED").get("blockedReason").isNull()).isTrue();
	}

	@Test
	void showsAnAssignedMechanicOnlyTheirMovesAndNoRollback() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.IN_PROGRESS, "0.00");

		JsonNode entries = parse(allowed(marioAuth, order.getId()).andExpect(status().isOk()).andReturn());

		Set<String> targets = new HashSet<>();
		entries.forEach(entry -> targets.add(entry.get("to").asString()));
		assertThat(targets).containsExactlyInAnyOrder("READY", "ON_HOLD");
	}

	@Test
	void showsAnOwnerCustomerAnEmptyListAndRefusesAnotherCustomerAMechanicWhoIsNotAssignedAndAnUnknownOrder() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "0.00");

		allowed(aliceAuth, order.getId()).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
		allowed(bobAuth, order.getId()).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
		allowed(olgaAuth, order.getId()).andExpect(status().isForbidden());
		allowed(olgaAuth, 987654L).andExpect(status().isForbidden());
		allowed(bobAuth, 987654L).andExpect(status().isForbidden());
		allowed(adminAuth, 987654L).andExpect(status().isNotFound());
	}

	@Test
	void keysACustomersAccessOnTheOrdersCustomerAndNotOnWhoOwnsTheVehicleNow() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "0.00");
		alicesCar.setCustomer(bob);
		vehicles.saveAndFlush(alicesCar);

		allowed(aliceAuth, order.getId()).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
		allowed(bobAuth, order.getId()).andExpect(status().isForbidden());
	}

	@Test
	void agreesWithTheMoveItselfForEveryEntryOfAnOrderInEveryOpenStatus() throws Exception {
		for (WorkOrderStatus status : EnumSet.complementOf(EnumSet.of(WorkOrderStatus.CLOSED, WorkOrderStatus.CANCELLED))) {
			JsonNode entries = parse(allowed(adminAuth, seedOrderWithAPartPayment(status).getId()).andExpect(status().isOk()).andReturn());

			for (JsonNode entry : entries) {
				String to = entry.get("to").asString();
				WorkOrder fresh = seedOrderWithAPartPayment(status);
				MvcResult result = transition(adminAuth, fresh.getId(), to, REASON).andReturn();
				if (entry.get("blockedReason").isNull()) {
					assertThat(result.getResponse().getStatus()).as("%s -> %s is listed as open", status, to).isEqualTo(200);
				} else {
					assertThat(result.getResponse().getStatus()).as("%s -> %s is listed as blocked", status, to).isEqualTo(409);
					assertThat(parse(result).get("detail").asString()).isEqualTo(entry.get("blockedReason").asString());
				}
			}
		}
	}

	// helpers

	private ResultActions transition(String auth, long orderId, String to, String reason) throws Exception {
		Map<String, Object> request = new java.util.HashMap<>();
		request.put("to", to);
		if (reason != null) {
			request.put("reason", reason);
		}
		return mockMvc.perform(post("/api/work-orders/{id}/transitions", orderId).header("Authorization", auth)
				.contentType(MediaType.APPLICATION_JSON).content(body(request)));
	}

	private ResultActions allowed(String auth, long orderId) throws Exception {
		return mockMvc.perform(get("/api/work-orders/{id}/allowed-transitions", orderId).header("Authorization", auth));
	}

	private ResultActions pay(String auth, long orderId, String amount) throws Exception {
		return mockMvc.perform(post("/api/work-orders/{id}/payments", orderId).header("Authorization", auth)
				.contentType(MediaType.APPLICATION_JSON).content("{\"amount\":" + amount + "}"));
	}

	private ResultActions addLine(String auth, long orderId, int quantity) throws Exception {
		return mockMvc.perform(post("/api/work-orders/{id}/line-items", orderId).header("Authorization", auth)
				.contentType(MediaType.APPLICATION_JSON).content(body(Map.of("serviceId", oilChange.getId(), "quantity", quantity))));
	}

	private JsonNode statusAuditEntries(long orderId) throws Exception {
		List<JsonNode> statusOnly = new ArrayList<>();
		for (JsonNode entry : allAuditEntries(orderId)) {
			if (entry.get("action").asString().startsWith("STATUS_")) {
				statusOnly.add(entry);
			}
		}
		return json.valueToTree(statusOnly);
	}

	/** The order's audit entries oldest first, read through the endpoint as an ADMIN would. */
	private JsonNode allAuditEntries(long orderId) throws Exception {
		MvcResult result = mockMvc.perform(get("/api/audit-log").header("Authorization", adminAuth)
						.param("entityType", "WORK_ORDER").param("entityId", String.valueOf(orderId)).param("sort", "id,asc")
						.param("size", "100"))
				.andExpect(status().isOk()).andReturn();
		return parse(result).get("content");
	}

	private static JsonNode entryFor(JsonNode entries, String to) {
		for (JsonNode entry : entries) {
			if (entry.get("to").asString().equals(to)) {
				return entry;
			}
		}
		throw new AssertionError("no entry for " + to + " in " + entries);
	}

	private WorkOrder seedOrder(WorkOrderStatus status, String total) {
		WorkOrder order = TestData.workOrder(alice, alicesCar, adminEmployee);
		order.setMechanic(mario);
		order.setStatus(status);
		order.setTotal(new BigDecimal(total));
		return orders.saveAndFlush(order);
	}

	private void seedPayment(WorkOrder order, String amount) {
		payments.saveAndFlush(TestData.payment(order, amount, adminAccount));
	}

	/** An order of total 100.00 with a payment of 30.00 recorded, so the balance is not zero and payments exist. */
	private WorkOrder seedOrderWithAPartPayment(WorkOrderStatus status) {
		WorkOrder order = seedOrder(status, "100.00");
		seedPayment(order, "30.00");
		return order;
	}

	private String storedStatus(WorkOrder order) {
		return jdbc.queryForObject("select status from work_order where id = ?", String.class, order.getId());
	}

	private int auditCount(WorkOrder order) {
		return jdbc.queryForObject("select count(*) from audit_log where entity_type = 'WORK_ORDER' and entity_id = ?",
				Integer.class, order.getId());
	}

	private String body(Map<String, Object> fields) {
		return json.writeValueAsString(fields);
	}

	private JsonNode parse(MvcResult result) throws Exception {
		return json.readTree(result.getResponse().getContentAsString());
	}

	private String token(String username, Long accountId, Role role, Long employeeId, Long customerId) {
		AccountUserDetails details = new AccountUserDetails(username, "not-a-real-hash", accountId, role, employeeId, customerId,
				true);
		return "Bearer " + jwtService.issue(details).accessToken();
	}

}
