package com.epam.carrepair.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Payment;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.PaymentRepository;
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
import org.junit.jupiter.params.provider.ValueSource;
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
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Payment endpoints through the real filter chain, method security, the access policy, the Ready window, the database
 * and the audit log. Tokens come from {@link JwtService}; the administrator's login is a real row (a payment records it
 * as {@code recorded_by}), created inside the test transaction and rolled back with it, so nothing is committed and
 * {@code AdminBootstrapRunnerIT} is unaffected. The test and the requests share one persistence context: state a test
 * changes directly goes through the repositories. The version bump and the committed concurrent behaviour are proven in
 * {@code PaymentConcurrencyIT}, because they happen at commit.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PaymentControllerIT {

	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final Pattern MONEY_FIELD = Pattern.compile("\"(total|outstandingBalance|amount)\":([^,}\\]]+)");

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

	private Employee adminEmployee;
	private UserAccount adminAccount;
	private Employee mario;
	private Employee olga;
	private Customer alice;
	private Customer bob;
	private Vehicle alicesCar;

	private String adminAuth;
	private String marioAuth;
	private String olgaAuth;
	private String aliceAuth;
	private String bobAuth;

	@BeforeEach
	void seedPeopleAndTokens() {
		adminEmployee = employees.save(TestData.employee().fullName("Ada Admin").role(Role.ADMIN).build());
		adminAccount = accounts.save(TestData.accountFor(adminEmployee, "pay-it-admin"));
		mario = employees.save(TestData.employee().fullName("Mario Mechanic").build());
		olga = employees.save(TestData.employee().fullName("Olga Other").build());
		alice = customers.save(TestData.customer().fullName("Alice Example").phone("+34600111222").build());
		bob = customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());
		alicesCar = vehicles.save(TestData.vehicle(alice).vin("JTDKN3DU0A0000001").licensePlate("ABC-1234").build());

		adminAuth = token("pay-it-admin", adminAccount.getId(), Role.ADMIN, adminEmployee.getId(), null);
		marioAuth = token("mario", 9101L, Role.MECHANIC, mario.getId(), null);
		olgaAuth = token("olga", 9102L, Role.MECHANIC, olga.getId(), null);
		aliceAuth = token("alice", 9103L, Role.CUSTOMER, null, alice.getId());
		bobAuth = token("bob", 9104L, Role.CUSTOMER, null, bob.getId());
	}

	// record, correct, remove as ADMIN

	@Test
	void letsAnAdminRecordCorrectAndRemoveAPaymentAndAnswersWithTheNewBalanceEachTime() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");

		MvcResult recorded = record(adminAuth, order, "40.00")
				.andExpect(status().isCreated())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.payment.amount").value(40.00))
				.andExpect(jsonPath("$.payment.recordedBy").value("pay-it-admin"))
				.andExpect(jsonPath("$.payment.paidAt").exists())
				.andExpect(jsonPath("$.order.total").value(100.00))
				.andExpect(jsonPath("$.order.outstandingBalance").value(60.00))
				.andReturn();
		assertThat(recorded.getResponse().getContentAsString()).contains("\"amount\":40.00").contains("\"outstandingBalance\":60.00");
		long paymentId = parse(recorded).get("payment").get("id").asLong();
		assertThat(sumOfStoredPayments(order)).isEqualByComparingTo("40.00");

		MvcResult corrected = change(adminAuth, order, paymentId, "55.50")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.payment.id").value(paymentId))
				.andExpect(jsonPath("$.payment.amount").value(55.50))
				.andExpect(jsonPath("$.order.outstandingBalance").value(44.50))
				.andReturn();
		assertThat(corrected.getResponse().getContentAsString()).contains("\"outstandingBalance\":44.50");
		assertThat(sumOfStoredPayments(order)).isEqualByComparingTo("55.50");

		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), paymentId)
						.header("Authorization", adminAuth).param("reason", "Entered against the wrong order"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.payment.id").value(paymentId))
				.andExpect(jsonPath("$.payment.amount").value(55.50))
				.andExpect(jsonPath("$.order.outstandingBalance").value(100.00));
		assertThat(sumOfStoredPayments(order)).isEqualByComparingTo("0.00");
		assertThat(payments.findAll()).isEmpty();
	}

	@Test
	void storesTheCallersAccountAsTheRecordingLoginAndNeverChangesItOnACorrection() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long paymentId = recordedId(record(adminAuth, order, "10.00").andExpect(status().isCreated()).andReturn());

		change(adminAuth, order, paymentId, "20.00").andExpect(status().isOk());

		Map<String, Object> row = jdbc.queryForMap("select recorded_by, paid_at, amount from payment where id = ?", paymentId);
		assertThat(((Number) row.get("RECORDED_BY")).longValue()).isEqualTo(adminAccount.getId());
		assertThat(row.get("PAID_AT")).isNotNull();
		assertThat((BigDecimal) row.get("AMOUNT")).isEqualByComparingTo("20.00");
	}

	@Test
	void addsTenCentsAndTwentyCentsExactlyAgainstAThirtyCentOrderAndLeavesNothingOutstanding() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "0.30");

		record(adminAuth, order, "0.10").andExpect(status().isCreated()).andExpect(jsonPath("$.order.outstandingBalance").value(0.20));
		MvcResult second = record(adminAuth, order, "0.20").andExpect(status().isCreated())
				.andExpect(jsonPath("$.order.outstandingBalance").value(0.00)).andReturn();

		assertThat(second.getResponse().getContentAsString()).contains("\"outstandingBalance\":0.00");
		assertThat(sumOfStoredPayments(order)).isEqualByComparingTo("0.30");
		record(adminAuth, order, "0.01").andExpect(status().isConflict());
	}

	@Test
	void writesOneAuditEntryPerChangeWithTheAmountsAndTheReasonOfTheDelete() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long paymentId = recordedId(record(adminAuth, order, "40.00").andReturn());
		change(adminAuth, order, paymentId, "35.00").andExpect(status().isOk());
		change(adminAuth, order, paymentId, "35.00").andExpect(status().isOk());
		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), paymentId)
				.header("Authorization", adminAuth).param("reason", "  Refunded in cash  ")).andExpect(status().isOk());

		MvcResult audit = mockMvc.perform(get("/api/audit-log").header("Authorization", adminAuth)
						.param("entityType", "WORK_ORDER").param("entityId", String.valueOf(order.getId())).param("sort", "id,asc"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(3))
				.andReturn();
		JsonNode entries = parse(audit).get("content");
		String prefix = "payment=" + paymentId + " amount=";
		assertThat(entries.get(0).get("action").asString()).isEqualTo("PAYMENT_RECORDED");
		assertThat(entries.get(0).get("oldValue").isNull()).isTrue();
		assertThat(entries.get(0).get("newValue").asString()).isEqualTo(prefix + "40.00");
		assertThat(entries.get(1).get("action").asString()).isEqualTo("PAYMENT_UPDATED");
		assertThat(entries.get(1).get("oldValue").asString()).isEqualTo(prefix + "40.00");
		assertThat(entries.get(1).get("newValue").asString()).isEqualTo(prefix + "35.00");
		assertThat(entries.get(2).get("action").asString()).isEqualTo("PAYMENT_DELETED");
		assertThat(entries.get(2).get("oldValue").asString()).isEqualTo(prefix + "35.00");
		assertThat(entries.get(2).get("newValue").isNull()).isTrue();
		assertThat(entries.get(2).get("reason").asString()).isEqualTo("Refunded in cash");
		assertThat(entries.get(0).get("actorUsername").asString()).isEqualTo("pay-it-admin");
		assertThat(entries.get(0).get("actorAccountId").asLong()).isEqualTo(adminAccount.getId());
	}

	@Test
	void keepsEveryMoneyValueInTheJsonAtExactlyTwoDecimals() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long paymentId = recordedId(record(adminAuth, order, "40").andExpect(status().isCreated()).andReturn());

		List<String> bodies = List.of(
				change(adminAuth, order, paymentId, "50").andReturn().getResponse().getContentAsString(),
				mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", adminAuth))
						.andReturn().getResponse().getContentAsString(),
				mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", aliceAuth))
						.andReturn().getResponse().getContentAsString(),
				mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth))
						.andReturn().getResponse().getContentAsString(),
				mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", aliceAuth))
						.andReturn().getResponse().getContentAsString());

		for (String raw : bodies) {
			Matcher matcher = MONEY_FIELD.matcher(raw);
			int found = 0;
			while (matcher.find()) {
				found++;
				assertThat(matcher.group(2)).as("%s in %s", matcher.group(1), raw).matches("-?\\d+\\.\\d{2}");
			}
			assertThat(found).as("money fields found in %s", raw).isGreaterThanOrEqualTo(1);
		}
		assertThat(bodies.get(0)).contains("\"amount\":50.00").contains("\"outstandingBalance\":50.00");
	}

	// the amount rules

	@Test
	void rejectsAnOverpaymentWith409AndKeepsTheBalance() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		record(adminAuth, order, "60.00").andExpect(status().isCreated());

		record(adminAuth, order, "40.01")
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		record(adminAuth, order, "40.00").andExpect(status().isCreated()).andExpect(jsonPath("$.order.outstandingBalance").value(0.00));

		assertThat(sumOfStoredPayments(order)).isEqualByComparingTo("100.00");
		assertThat(auditCount(order)).isEqualTo(2);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "0.00", "-1", "-0.01", "0.001", "0.005", "10.555", "1e999999999", "1e-999999999",
			"-1e999999999", "99999999999.00", "10000000000", "\"abc\"", "null", "true", "[]", "{}"})
	void rejectsAnAmountThatIsNotAPositiveMoneyValueWith400AndStoresNothing(String amount) throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long paymentId = payments.saveAndFlush(TestData.payment(order, "10.00", adminAccount)).getId();

		for (ResultActions attempt : List.of(record(adminAuth, order, amount), change(adminAuth, order, paymentId, amount))) {
			attempt.andExpect(status().isBadRequest())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
		}

		assertThat(sumOfStoredPayments(order)).isEqualByComparingTo("10.00");
		assertThat(payments.count()).isEqualTo(1);
		assertThat(auditCount(order)).isZero();
	}

	@Test
	void namesTheAmountFieldAndRejectsAMissingFieldAndAnEmptyBody() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");

		mockMvc.perform(post("/api/work-orders/{id}/payments", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"amount\":0.005}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors[0].field").value("amount"));
		mockMvc.perform(post("/api/work-orders/{id}/payments", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("amount"));
		mockMvc.perform(post("/api/work-orders/{id}/payments", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "malformed-request"));
		assertThat(payments.count()).isZero();
	}

	@Test
	void ignoresAnIdAPaidAtAndARecordingLoginSentByTheClient() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");

		MvcResult result = mockMvc.perform(post("/api/work-orders/{id}/payments", order.getId())
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON)
						.content("{\"amount\":10.00,\"id\":1,\"paidAt\":\"2001-01-01T00:00:00Z\",\"recordedBy\":\"someone-else\"}"))
				.andExpect(status().isCreated()).andReturn();

		JsonNode payment = parse(result).get("payment");
		assertThat(payment.get("recordedBy").asString()).isEqualTo("pay-it-admin");
		assertThat(Instant.parse(payment.get("paidAt").asString())).isAfter(Instant.parse("2020-01-01T00:00:00Z"));
	}

	@Test
	void acceptsAPaymentOfARaisedLowerAndExactAmountsOnAnOverpaidOrder() throws Exception {
		// total 60 after a line removal, one payment of 100 recorded earlier
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "60.00");
		long paymentId = payments.saveAndFlush(TestData.payment(order, "100.00", adminAccount)).getId();

		detail(adminAuth, order).andExpect(jsonPath("$.outstandingBalance").value(-40.00));
		change(adminAuth, order, paymentId, "90.00").andExpect(status().isOk())
				.andExpect(jsonPath("$.order.outstandingBalance").value(-30.00));
		change(adminAuth, order, paymentId, "60.00").andExpect(status().isOk())
				.andExpect(jsonPath("$.order.outstandingBalance").value(0.00));
		change(adminAuth, order, paymentId, "70.00").andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));

		assertThat(sumOfStoredPayments(order)).isEqualByComparingTo("60.00");
		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), paymentId)
						.header("Authorization", adminAuth).param("reason", "Customer refunded"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.order.outstandingBalance").value(60.00));
	}

	@Test
	void deletesAnOverpaidPaymentOutright() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "60.00");
		long paymentId = payments.saveAndFlush(TestData.payment(order, "100.00", adminAccount)).getId();

		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), paymentId)
						.header("Authorization", adminAuth).param("reason", "Overpaid"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.order.outstandingBalance").value(60.00));
		assertThat(payments.count()).isZero();
	}

	@Test
	void treatsAnUpdateToTheCurrentAmountAsANoOpWithoutAnAuditEntry() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long paymentId = recordedId(record(adminAuth, order, "40.00").andReturn());

		change(adminAuth, order, paymentId, "40.00").andExpect(status().isOk())
				.andExpect(jsonPath("$.order.outstandingBalance").value(60.00));

		assertThat(auditCount(order)).isEqualTo(1);
	}

	// the delete reason

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "   \t"})
	void rejectsABlankReasonOnDeleteWith400AndKeepsThePayment(String reason) throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long paymentId = payments.saveAndFlush(TestData.payment(order, "10.00", adminAccount)).getId();

		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), paymentId)
						.header("Authorization", adminAuth).param("reason", reason))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.errors[0].field").value("reason"));

		assertThat(payments.count()).isEqualTo(1);
		assertThat(auditCount(order)).isZero();
	}

	@Test
	void rejectsAMissingReasonOnDeleteWith400AndKeepsThePayment() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long paymentId = payments.saveAndFlush(TestData.payment(order, "10.00", adminAccount)).getId();

		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), paymentId).header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

		assertThat(payments.count()).isEqualTo(1);
	}

	@Test
	void acceptsAReasonOfExactlyThousandCharactersAndRejectsOneMoreAndStoresItWhole() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long first = payments.saveAndFlush(TestData.payment(order, "10.00", adminAccount)).getId();
		long second = payments.saveAndFlush(TestData.payment(order, "10.00", adminAccount)).getId();

		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), first)
						.header("Authorization", adminAuth).param("reason", "x".repeat(1001)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("reason"));
		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), second)
						.header("Authorization", adminAuth).param("reason", "y".repeat(1000)))
				.andExpect(status().isOk());

		String stored = jdbc.queryForObject("select reason from audit_log where action = 'PAYMENT_DELETED' and entity_id = ?",
				String.class, order.getId());
		assertThat(stored).isEqualTo("y".repeat(1000));
		assertThat(payments.count()).isEqualTo(1);
	}

	// the status window

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "READY")
	void rejectsRecordingCorrectingAndRemovingWith409UnlessTheOrderIsReady(WorkOrderStatus status) throws Exception {
		WorkOrder order = seedOrder(status, "100.00");
		long paymentId = payments.saveAndFlush(TestData.payment(order, "10.00", adminAccount)).getId();

		for (ResultActions attempt : List.of(record(adminAuth, order, "10.00"), change(adminAuth, order, paymentId, "5.00"),
				mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), paymentId)
						.header("Authorization", adminAuth).param("reason", "because")))) {
			attempt.andExpect(status().isConflict())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"))
					.andExpect(jsonPath("$.detail").value(containsString(status.name())));
		}

		assertThat(sumOfStoredPayments(order)).isEqualByComparingTo("10.00");
		assertThat(auditCount(order)).isZero();
	}

	@Test
	void doesNotMoveTheOrderToPaidWhenTheBalanceReachesZero() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "50.00");

		record(adminAuth, order, "50.00").andExpect(status().isCreated())
				.andExpect(jsonPath("$.order.status").value("READY"));

		assertThat(jdbc.queryForObject("select status from work_order where id = ?", String.class, order.getId())).isEqualTo("READY");
	}

	// scoping to the order

	@Test
	void answers404ForAPaymentOfAnotherOrderOnUpdateAndDeleteAndLeavesItAlone() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		WorkOrder other = seedOrder(WorkOrderStatus.READY, "100.00");
		long othersPayment = payments.saveAndFlush(TestData.payment(other, "10.00", adminAccount)).getId();

		change(adminAuth, order, othersPayment, "5.00").andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), othersPayment)
						.header("Authorization", adminAuth).param("reason", "wrong"))
				.andExpect(status().isNotFound());
		change(adminAuth, order, 987654L, "5.00").andExpect(status().isNotFound());

		assertThat(sumOfStoredPayments(other)).isEqualByComparingTo("10.00");
	}

	@Test
	void answers404ForAnUnknownOrderToAnAdminOnEveryEndpoint() throws Exception {
		mockMvc.perform(post("/api/work-orders/{id}/payments", 987654L).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(amountBody("10.00")))
				.andExpect(status().isNotFound());
		mockMvc.perform(put("/api/work-orders/{id}/payments/{pid}", 987654L, 1L).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(amountBody("10.00")))
				.andExpect(status().isNotFound());
		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", 987654L, 1L).header("Authorization", adminAuth)
						.param("reason", "r"))
				.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/work-orders/{id}/payments", 987654L).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());
	}

	// who may write

	@Test
	void refusesTheAssignedMechanicAnotherMechanicAndEveryCustomerOnEveryWriteAndChangesNothing() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		long paymentId = payments.saveAndFlush(TestData.payment(order, "10.00", adminAccount)).getId();

		for (String auth : List.of(marioAuth, olgaAuth, aliceAuth, bobAuth)) {
			record(auth, order, "10.00").andExpect(status().isForbidden())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
			change(auth, order, paymentId, "5.00").andExpect(status().isForbidden());
			mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), paymentId)
					.header("Authorization", auth).param("reason", "because")).andExpect(status().isForbidden());
		}

		assertThat(sumOfStoredPayments(order)).isEqualByComparingTo("10.00");
		assertThat(payments.count()).isEqualTo(1);
		assertThat(auditCount(order)).isZero();
	}

	@Test
	void answers401WithoutATokenOnEveryEndpoint() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");

		mockMvc.perform(post("/api/work-orders/{id}/payments", order.getId()).contentType(MediaType.APPLICATION_JSON)
				.content(amountBody("10.00"))).andExpect(status().isUnauthorized());
		mockMvc.perform(put("/api/work-orders/{id}/payments/{pid}", order.getId(), 1L).contentType(MediaType.APPLICATION_JSON)
				.content(amountBody("10.00"))).andExpect(status().isUnauthorized());
		mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", order.getId(), 1L).param("reason", "r"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId())).andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	// reading

	@Test
	void listsTheOrdersPaymentsForAnAdminNewestFirstWithTheRecordingLogin() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		payments.saveAndFlush(new Payment(order, new BigDecimal("10.00"), Instant.parse("2026-12-10T10:00:00Z"), adminAccount));
		payments.saveAndFlush(new Payment(order, new BigDecimal("20.00"), Instant.parse("2026-12-12T10:00:00Z"), adminAccount));
		payments.saveAndFlush(new Payment(order, new BigDecimal("30.00"), Instant.parse("2026-12-11T10:00:00Z"), adminAccount));

		mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(3))
				.andExpect(jsonPath("$.content[0].amount").value(20.00))
				.andExpect(jsonPath("$.content[1].amount").value(30.00))
				.andExpect(jsonPath("$.content[2].amount").value(10.00))
				.andExpect(jsonPath("$.content[0].recordedBy").value("pay-it-admin"))
				.andExpect(jsonPath("$.content[0].paidAt").exists());
	}

	@Test
	void pagesTheListWithTheMetadataAndSortsByAWhitelistedField() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "1000.00");
		for (String amount : List.of("50.00", "10.00", "40.00", "20.00", "30.00")) {
			payments.saveAndFlush(TestData.payment(order, amount, adminAccount));
		}

		mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", adminAuth)
						.param("page", "1").param("size", "2").param("sort", "amount,asc"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(1))
				.andExpect(jsonPath("$.size").value(2))
				.andExpect(jsonPath("$.totalElements").value(5))
				.andExpect(jsonPath("$.totalPages").value(3))
				.andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[0].amount").value(30.00))
				.andExpect(jsonPath("$.content[1].amount").value(40.00));
		mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", adminAuth)
						.param("page", "2").param("size", "2").param("sort", "amount,asc"))
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.content[0].amount").value(50.00));
		mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", adminAuth)
						.param("size", "500"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.size").value(100))
				.andExpect(jsonPath("$.totalPages").value(1));
	}

	@ParameterizedTest
	@ValueSource(strings = {"page=-1", "size=0", "size=-5", "sort=recordedBy", "sort=id", "sort=amount,sideways", "sort=amount,asc,x"})
	void rejectsInvalidPagingAndSortParametersWith400(String query) throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		String[] pair = query.split("=", 2);

		mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", adminAuth).param(pair[0], pair[1]))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"));
	}

	@Test
	void showsTheCustomerTheOrderWasPlacedUnderItsPaymentsWithoutTheRecordingLogin() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		payments.saveAndFlush(TestData.payment(order, "40.00", adminAccount));

		MvcResult result = mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].amount").value(40.00))
				.andReturn();

		JsonNode first = parse(result).get("content").get(0);
		assertThat(first.has("recordedBy")).isFalse();
		assertThat(result.getResponse().getContentAsString()).doesNotContain("pay-it-admin");
	}

	@Test
	void refusesAnotherCustomerWith403AndGivesAnUnknownOrderTheSameAnswer() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		payments.saveAndFlush(TestData.payment(order, "40.00", adminAccount));

		MvcResult foreign = mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", bobAuth))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"))
				.andReturn();
		MvcResult unknown = mockMvc.perform(get("/api/work-orders/{id}/payments", 987654L).header("Authorization", bobAuth))
				.andExpect(status().isForbidden())
				.andReturn();

		JsonNode a = parse(foreign);
		JsonNode b = parse(unknown);
		assertThat(a.get("type")).isEqualTo(b.get("type"));
		assertThat(a.get("title")).isEqualTo(b.get("title"));
		assertThat(a.get("detail")).isEqualTo(b.get("detail"));
		assertThat(foreign.getResponse().getContentAsString()).doesNotContain("40.00");
	}

	@Test
	void refusesAMechanicOnTheListEvenForTheAssignedOrderAndForAnUnknownOne() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		payments.saveAndFlush(TestData.payment(order, "40.00", adminAccount));

		for (String path : List.of("/api/work-orders/" + order.getId() + "/payments", "/api/work-orders/987654/payments")) {
			mockMvc.perform(get(path).header("Authorization", marioAuth))
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
			mockMvc.perform(get(path).header("Authorization", olgaAuth)).andExpect(status().isForbidden());
		}
	}

	@Test
	void keysACustomersAccessOnTheOrdersCustomerAndNotOnWhoOwnsTheVehicleNow() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		payments.saveAndFlush(TestData.payment(order, "40.00", adminAccount));
		alicesCar.setCustomer(bob);
		vehicles.saveAndFlush(alicesCar);

		mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", bobAuth))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1));
	}

	@Test
	void keepsAnOrdersPaymentsOutOfAnotherOrdersList() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "100.00");
		WorkOrder other = seedOrder(WorkOrderStatus.READY, "100.00");
		payments.saveAndFlush(TestData.payment(order, "40.00", adminAccount));
		payments.saveAndFlush(TestData.payment(other, "15.00", adminAccount));

		mockMvc.perform(get("/api/work-orders/{id}/payments", order.getId()).header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].amount").value(40.00));
	}

	// the order detail

	@Test
	void reportsTheOutstandingBalanceOfTheOrderDetailAsTheTotalMinusThePaymentsForEveryRole() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.READY, "119.29");
		payments.saveAndFlush(TestData.payment(order, "0.10", adminAccount));
		payments.saveAndFlush(TestData.payment(order, "0.20", adminAccount));
		payments.saveAndFlush(TestData.payment(order, "19.99", adminAccount));

		for (String auth : List.of(adminAuth, marioAuth, aliceAuth)) {
			mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", auth))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.total").value(119.29))
					.andExpect(jsonPath("$.outstandingBalance").value(99.00));
		}
		record(adminAuth, order, "99.00").andExpect(status().isCreated());
		detail(adminAuth, order).andExpect(jsonPath("$.outstandingBalance").value(0.00));
		detail(aliceAuth, order).andExpect(jsonPath("$.outstandingBalance").value(0.00));
	}

	// helpers

	private ResultActions record(String auth, WorkOrder order, String amount) throws Exception {
		return mockMvc.perform(post("/api/work-orders/{id}/payments", order.getId()).header("Authorization", auth)
				.contentType(MediaType.APPLICATION_JSON).content(amountBody(amount)));
	}

	private ResultActions change(String auth, WorkOrder order, long paymentId, String amount) throws Exception {
		return mockMvc.perform(put("/api/work-orders/{id}/payments/{pid}", order.getId(), paymentId)
				.header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(amountBody(amount)));
	}

	private ResultActions detail(String auth, WorkOrder order) throws Exception {
		return mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", auth)).andExpect(status().isOk());
	}

	/** The amount goes into the JSON text as given (a number token, not a string), so the exact digits reach the server. */
	private static String amountBody(String amount) {
		return "{\"amount\":" + amount + "}";
	}

	private long recordedId(MvcResult result) throws Exception {
		return parse(result).get("payment").get("id").asLong();
	}

	private WorkOrder seedOrder(WorkOrderStatus status, String total) {
		WorkOrder order = TestData.workOrder(alice, alicesCar, adminEmployee);
		order.setMechanic(mario);
		order.setStatus(status);
		order.setTotal(new BigDecimal(total));
		return orders.saveAndFlush(order);
	}

	private BigDecimal sumOfStoredPayments(WorkOrder order) {
		return jdbc.queryForObject("select coalesce(sum(amount), 0) from payment where work_order_id = ?", BigDecimal.class,
				order.getId());
	}

	private int auditCount(WorkOrder order) {
		return jdbc.queryForObject("select count(*) from audit_log where entity_type = 'WORK_ORDER' and entity_id = ?",
				Integer.class, order.getId());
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
