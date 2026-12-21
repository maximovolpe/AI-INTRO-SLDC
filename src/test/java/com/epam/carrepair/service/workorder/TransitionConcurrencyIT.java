package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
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
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.dto.TransitionRequestDto;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * A transition against a payment change on one order, from two threads, in real committed transactions and through the
 * real endpoints (so the answers are the HTTP statuses a client gets). Both run under the order's write lock, so they
 * happen one after the other and the second one judges the first one's committed result: an order can never end up Paid
 * with a balance that is not zero. The race is repeated and two deterministic variants hold the order lock in a third
 * transaction as the ordering aid, so both possible orders are proven on every run and not only when the scheduler
 * happens to produce them. The login behind the payments is a real row (the foreign key needs it); every row this class
 * commits, the login and its employee included, is removed afterwards, so {@code AdminBootstrapRunnerIT} is unaffected.
 * Every wait is bounded.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Timeout(value = 90, unit = TimeUnit.SECONDS)
class TransitionConcurrencyIT {

	private static final long WAIT_SECONDS = 10;

	/** How long the second thread is observed while it should be waiting for the lock holder. */
	private static final long BLOCKED_OBSERVATION_MILLIS = 500;

	private static final String PHONE = "+34600999301";
	private static final String VIN = "TRCC2TEST00000001";
	private static final String EMPLOYEE_NAME = "Trans Lock Admin";
	private static final String USERNAME = "trans-lock-admin";

	@MockitoBean
	private CurrentActor actor;

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private TransitionService transitionService;
	@Autowired
	private PaymentService paymentService;
	@Autowired
	private WorkOrderRepository orders;
	@Autowired
	private PaymentRepository payments;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private UserAccountRepository accounts;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private JdbcTemplate jdbc;

	private TransactionTemplate transaction;
	private ExecutorService executor;
	private Long orderId;
	private Long paymentId;
	private String adminAuth;

	@BeforeEach
	void seedAReadyOrderThatIsPaidInFull() {
		transaction = new TransactionTemplate(transactionManager);
		executor = Executors.newFixedThreadPool(3);
		transaction.executeWithoutResult(status -> {
			Employee admin = employees.save(TestData.employee().fullName(EMPLOYEE_NAME).role(Role.ADMIN).build());
			UserAccount account = accounts.save(TestData.accountFor(admin, USERNAME));
			Customer customer = customers.save(TestData.customer().fullName("Trans Lock Customer").phone(PHONE).build());
			Vehicle vehicle = vehicles.save(TestData.vehicle(customer).vin(VIN).licensePlate("TRL-0001").build());
			WorkOrder order = TestData.workOrder(customer, vehicle, admin);
			order.setMechanic(employees.save(TestData.employee().fullName("Trans Lock Mechanic").build()));
			order.setStatus(WorkOrderStatus.READY);
			order.setTotal(new BigDecimal("100.00"));
			orderId = orders.saveAndFlush(order).getId();
			paymentId = payments.saveAndFlush(TestData.payment(order, "100.00", account)).getId();
			when(actor.role()).thenReturn(Role.ADMIN);
			when(actor.employeeId()).thenReturn(admin.getId());
			when(actor.accountId()).thenReturn(account.getId());
			when(actor.username()).thenReturn(USERNAME);
			adminAuth = "Bearer " + jwtService.issue(
					new AccountUserDetails(USERNAME, "not-a-real-hash", account.getId(), Role.ADMIN, admin.getId(), null, true)).accessToken();
		});
	}

	@AfterEach
	void removeTheCommittedRows() {
		executor.shutdownNow();
		String orderIds = "select id from work_order where vehicle_id in (select id from vehicle where vin = ?)";
		jdbc.update("delete from audit_log where entity_type = 'WORK_ORDER' and entity_id in (" + orderIds + ")", VIN);
		jdbc.update("delete from payment where work_order_id in (" + orderIds + ")", VIN);
		jdbc.update("delete from work_order where vehicle_id in (select id from vehicle where vin = ?)", VIN);
		jdbc.update("delete from vehicle where vin = ?", VIN);
		jdbc.update("delete from customer where phone = ?", PHONE);
		jdbc.update("delete from user_account where username = ?", USERNAME);
		jdbc.update("delete from employee where full_name in (?, ?)", EMPLOYEE_NAME, "Trans Lock Mechanic");
	}

	@RepeatedTest(8)
	void neverLeavesAPaidOrderWithABalanceWhenAPaymentIsDeletedWhileTheOrderIsMarkedPaid() throws Exception {
		CountDownLatch go = new CountDownLatch(1);
		Future<Integer> markPaid = executor.submit(() -> {
			awaitOrFail(go);
			return markPaid();
		});
		Future<Integer> deletePayment = executor.submit(() -> {
			awaitOrFail(go);
			return deletePayment();
		});
		go.countDown();
		int transitionStatus = markPaid.get(WAIT_SECONDS, TimeUnit.SECONDS);
		int deleteStatus = deletePayment.get(WAIT_SECONDS, TimeUnit.SECONDS);

		if (transitionStatus == 200) {
			assertThat(deleteStatus).as("the delete lost the race: the order is Paid, not Ready").isEqualTo(409);
			assertThat(storedStatus()).isEqualTo("PAID");
			assertThat(storedPaymentSum()).as("a Paid order keeps its full payment").isEqualByComparingTo("100.00");
			assertThat(auditActions()).containsExactly("STATUS_CHANGE");
		} else {
			assertThat(transitionStatus).as("the transition lost the race: refused with 409").isEqualTo(409);
			assertThat(deleteStatus).isEqualTo(200);
			assertThat(storedStatus()).isEqualTo("READY");
			assertThat(storedPaymentSum()).isEqualByComparingTo("0.00");
			assertThat(auditActions()).containsExactly("PAYMENT_DELETED");
		}
		assertThat(paidWithABalance()).as("never Paid with a balance that is not zero").isFalse();
	}

	@Test
	void refusesPaidWhenTheDeleteHoldingTheLockCommitsFirst() throws Exception {
		CountDownLatch deleted = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch transitionAnswered = new CountDownLatch(1);
		Future<?> holder = executor.submit(() -> transaction.executeWithoutResult(status -> {
			paymentService.delete(orderId, paymentId, "Refunded");
			deleted.countDown();
			awaitOrFail(release);
		}));
		assertThat(deleted.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("the delete holds the order lock").isTrue();

		Future<MockHttpServletResponse> markPaid = executor.submit(() -> {
			try {
				return markPaidResponse();
			} finally {
				transitionAnswered.countDown();
			}
		});
		assertThat(transitionAnswered.await(BLOCKED_OBSERVATION_MILLIS, TimeUnit.MILLISECONDS))
				.as("the transition must wait while the delete holds the order lock").isFalse();
		assertThat(markPaid.isDone()).isFalse();

		release.countDown();
		holder.get(WAIT_SECONDS, TimeUnit.SECONDS);
		MockHttpServletResponse answer = markPaid.get(WAIT_SECONDS, TimeUnit.SECONDS);
		assertThat(answer.getStatus()).as("the transition saw the committed delete").isEqualTo(409);
		assertThat(answer.getContentAsString()).as("refused for the balance it saw, not by a stale version")
				.contains("urn:car-repair:problem:precondition-failed");
		assertThat(storedStatus()).isEqualTo("READY");
		assertThat(storedPaymentSum()).isEqualByComparingTo("0.00");
		assertThat(auditActions()).containsExactly("PAYMENT_DELETED");
	}

	@Test
	void refusesTheDeleteWhenTheTransitionHoldingTheLockCommitsFirst() throws Exception {
		CountDownLatch moved = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch deleteAnswered = new CountDownLatch(1);
		Future<?> holder = executor.submit(() -> transaction.executeWithoutResult(status -> {
			transitionService.transition(orderId, new TransitionRequestDto(WorkOrderStatus.PAID, null));
			moved.countDown();
			awaitOrFail(release);
		}));
		assertThat(moved.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("the transition holds the order lock").isTrue();

		Future<Integer> deletePayment = executor.submit(() -> {
			try {
				return deletePayment();
			} finally {
				deleteAnswered.countDown();
			}
		});
		assertThat(deleteAnswered.await(BLOCKED_OBSERVATION_MILLIS, TimeUnit.MILLISECONDS))
				.as("the delete must wait while the transition holds the order lock").isFalse();
		assertThat(deletePayment.isDone()).isFalse();

		release.countDown();
		holder.get(WAIT_SECONDS, TimeUnit.SECONDS);
		assertThat(deletePayment.get(WAIT_SECONDS, TimeUnit.SECONDS)).as("the delete saw the order as Paid").isEqualTo(409);
		assertThat(storedStatus()).isEqualTo("PAID");
		assertThat(storedPaymentSum()).isEqualByComparingTo("100.00");
		assertThat(auditActions()).containsExactly("STATUS_CHANGE");
		assertThat(paidWithABalance()).isFalse();
	}

	@RepeatedTest(5)
	void judgesAPaymentThatCompletesTheBalanceAgainstTheTransitionOneAfterTheOther() throws Exception {
		jdbc.update("update payment set amount = 60.00 where id = ?", paymentId);
		CountDownLatch go = new CountDownLatch(1);
		Future<Integer> markPaid = executor.submit(() -> {
			awaitOrFail(go);
			return markPaid();
		});
		Future<Integer> payRest = executor.submit(() -> {
			awaitOrFail(go);
			return record("40.00");
		});
		go.countDown();
		int transitionStatus = markPaid.get(WAIT_SECONDS, TimeUnit.SECONDS);
		int paymentStatus = payRest.get(WAIT_SECONDS, TimeUnit.SECONDS);

		if (transitionStatus == 200) {
			// the payment came first and completed the balance; the order is then Paid and a later payment cannot exist
			assertThat(paymentStatus).isEqualTo(201);
			assertThat(storedStatus()).isEqualTo("PAID");
			assertThat(storedPaymentSum()).isEqualByComparingTo("100.00");
		} else {
			// the transition came first, saw 40.00 outstanding and was refused; the payment then went through
			assertThat(transitionStatus).isEqualTo(409);
			assertThat(paymentStatus).isEqualTo(201);
			assertThat(storedStatus()).isEqualTo("READY");
			assertThat(storedPaymentSum()).isEqualByComparingTo("100.00");
		}
		assertThat(paidWithABalance()).isFalse();
	}

	/** Moves the order to Paid through the endpoint; returns the HTTP status. */
	private int markPaid() throws Exception {
		return markPaidResponse().getStatus();
	}

	private MockHttpServletResponse markPaidResponse() throws Exception {
		return mockMvc.perform(post("/api/work-orders/{id}/transitions", orderId).header("Authorization", adminAuth)
				.contentType(MediaType.APPLICATION_JSON).content("{\"to\":\"PAID\"}")).andReturn().getResponse();
	}

	private int deletePayment() throws Exception {
		return mockMvc.perform(delete("/api/work-orders/{id}/payments/{pid}", orderId, paymentId).header("Authorization", adminAuth)
				.param("reason", "Refunded")).andReturn().getResponse().getStatus();
	}

	private int record(String amount) throws Exception {
		return mockMvc.perform(post("/api/work-orders/{id}/payments", orderId).header("Authorization", adminAuth)
				.contentType(MediaType.APPLICATION_JSON).content("{\"amount\":" + amount + "}")).andReturn().getResponse().getStatus();
	}

	private String storedStatus() {
		return jdbc.queryForObject("select status from work_order where id = ?", String.class, orderId);
	}

	private BigDecimal storedPaymentSum() {
		return jdbc.queryForObject("select coalesce(sum(amount), 0) from payment where work_order_id = ?", BigDecimal.class, orderId);
	}

	/** True when the stored status is PAID while the payments do not add up to the stored total. */
	private boolean paidWithABalance() {
		return jdbc.queryForObject("select count(*) from work_order w where w.id = ? and w.status = 'PAID' "
				+ "and w.total <> (select coalesce(sum(p.amount), 0) from payment p where p.work_order_id = w.id)", Integer.class,
				orderId) > 0;
	}

	private List<String> auditActions() {
		return jdbc.queryForList("select action from audit_log where entity_type = 'WORK_ORDER' and entity_id = ? order by id",
				orderId).stream().map(row -> (String) row.get("ACTION")).toList();
	}

	private static void awaitOrFail(CountDownLatch latch) {
		try {
			if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
				throw new IllegalStateException("latch was not released in time");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}

}
