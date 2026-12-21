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
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.audit.AuditAction;
import com.epam.carrepair.service.audit.AuditService;
import com.epam.carrepair.service.dto.PaymentChangeResponse;
import com.epam.carrepair.service.dto.PaymentRequest;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Payments on one order from two threads, in real committed transactions. The order row is locked by every payment
 * change, so two simultaneous payments run one after the other and the second one checks the balance against the first
 * one's committed payment: the balance can never go below zero. The version of the order moves on every committed
 * payment change although the order row itself is not edited, which only a committed transaction can show (it is applied
 * at commit). The login that records the payments is a real row (the foreign key needs it) and every row this class
 * commits, the login and its employee included, is removed afterwards, so {@code AdminBootstrapRunnerIT} is unaffected.
 * Every wait is bounded.
 */
@SpringBootTest
@Timeout(value = 90, unit = TimeUnit.SECONDS)
class PaymentConcurrencyIT {

	private static final long WAIT_SECONDS = 10;

	/** How long the second thread is observed while it should be waiting for the first. */
	private static final long BLOCKED_OBSERVATION_MILLIS = 500;

	private static final String PHONE = "+34600999101";
	private static final String VIN = "PAY2TEST000000001";
	private static final String EMPLOYEE_NAME = "Pay Lock Admin";
	private static final String USERNAME = "pay-lock-admin";

	@MockitoBean
	private CurrentActor actor;
	@MockitoSpyBean
	private AuditService auditService;

	@Autowired
	private PaymentService paymentService;
	@Autowired
	private WorkOrderRepository orders;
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

	@BeforeEach
	void seedAReadyOrderWithATotalOfOneHundred() {
		transaction = new TransactionTemplate(transactionManager);
		executor = Executors.newFixedThreadPool(2);
		transaction.executeWithoutResult(status -> {
			Employee admin = employees.save(TestData.employee().fullName(EMPLOYEE_NAME).role(Role.ADMIN).build());
			UserAccount account = accounts.save(TestData.accountFor(admin, USERNAME));
			Customer customer = customers.save(TestData.customer().fullName("Pay Lock Customer").phone(PHONE).build());
			Vehicle vehicle = vehicles.save(TestData.vehicle(customer).vin(VIN).licensePlate("PAY-0001").build());
			WorkOrder order = TestData.workOrder(customer, vehicle, admin);
			order.setStatus(WorkOrderStatus.READY);
			order.setTotal(new BigDecimal("100.00"));
			orderId = orders.saveAndFlush(order).getId();
			when(actor.role()).thenReturn(Role.ADMIN);
			when(actor.employeeId()).thenReturn(admin.getId());
			when(actor.accountId()).thenReturn(account.getId());
			when(actor.username()).thenReturn(USERNAME);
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
		jdbc.update("delete from employee where full_name = ?", EMPLOYEE_NAME);
	}

	@RepeatedTest(5)
	void givesExactlyOneOfTwoSimultaneousPaymentsOfSixtyAgainstABalanceOfOneHundredAndKeepsTheBalanceAboveZero() throws Exception {
		CountDownLatch go = new CountDownLatch(1);
		Future<Throwable> a = executor.submit(() -> pay(go, "60.00"));
		Future<Throwable> b = executor.submit(() -> pay(go, "60.00"));
		go.countDown();
		List<Throwable> outcomes = List.of(outcomeOf(a), outcomeOf(b));

		assertThat(outcomes).as("exactly one payment is accepted").filteredOn(Success.class::isInstance).hasSize(1);
		assertThat(outcomes).as("the other one is a conflict").filteredOn(ConflictException.class::isInstance).hasSize(1);
		assertThat(storedPaymentCount()).isEqualTo(1);
		assertThat(storedPaymentSum()).isEqualByComparingTo("60.00");
		assertThat(new BigDecimal("100.00").subtract(storedPaymentSum()).signum()).as("balance never below zero").isGreaterThanOrEqualTo(0);
		assertThat(auditActions()).containsExactly("PAYMENT_RECORDED");
		assertThat(version()).as("one version for the one accepted payment").isEqualTo(1L);
	}

	@Test
	void acceptsTwoSimultaneousPaymentsThatTogetherFitTheBalanceAndSumsThemExactly() throws Exception {
		CountDownLatch go = new CountDownLatch(1);
		Future<Throwable> a = executor.submit(() -> pay(go, "60.00"));
		Future<Throwable> b = executor.submit(() -> pay(go, "40.00"));
		go.countDown();

		assertThat(a.get(WAIT_SECONDS, TimeUnit.SECONDS)).isNull();
		assertThat(b.get(WAIT_SECONDS, TimeUnit.SECONDS)).isNull();

		assertThat(storedPaymentCount()).isEqualTo(2);
		assertThat(storedPaymentSum()).isEqualByComparingTo("100.00");
		assertThat(auditActions()).containsExactly("PAYMENT_RECORDED", "PAYMENT_RECORDED");
		assertThat(version()).isEqualTo(2L);
	}

	@Test
	void makesTheSecondPaymentWaitForTheFirstAndCheckTheBalanceAgainstItsCommittedPayment() throws Exception {
		CountDownLatch aHasRecorded = new CountDownLatch(1);
		CountDownLatch releaseA = new CountDownLatch(1);
		CountDownLatch bHasAnswered = new CountDownLatch(1);

		Future<?> a = executor.submit(() -> transaction.executeWithoutResult(status -> {
			paymentService.record(orderId, new PaymentRequest(new BigDecimal("60.00")));
			aHasRecorded.countDown();
			awaitOrFail(releaseA);
		}));
		assertThat(aHasRecorded.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("A recorded its payment").isTrue();

		Future<Throwable> b = executor.submit(() -> {
			try {
				return pay(null, "60.00");
			} finally {
				bHasAnswered.countDown();
			}
		});

		assertThat(bHasAnswered.await(BLOCKED_OBSERVATION_MILLIS, TimeUnit.MILLISECONDS))
				.as("the second payment must wait while the first transaction holds the order lock").isFalse();
		assertThat(b.isDone()).isFalse();

		releaseA.countDown();
		a.get(WAIT_SECONDS, TimeUnit.SECONDS);
		assertThat(b.get(WAIT_SECONDS, TimeUnit.SECONDS)).as("B saw A's committed payment").isInstanceOf(ConflictException.class);

		assertThat(storedPaymentSum()).isEqualByComparingTo("60.00");
		assertThat(storedPaymentCount()).isEqualTo(1);
	}

	@Test
	void movesTheOrderVersionOnEveryCommittedPaymentChangeAlthoughTheOrderRowIsNotEdited() {
		long before = version();

		PaymentChangeResponse recorded = paymentService.record(orderId, new PaymentRequest(new BigDecimal("40.00")));
		assertThat(version()).as("after recording").isEqualTo(before + 1);

		paymentService.update(orderId, recorded.payment().id(), new PaymentRequest(new BigDecimal("30.00")));
		assertThat(version()).as("after a correction").isEqualTo(before + 2);

		paymentService.update(orderId, recorded.payment().id(), new PaymentRequest(new BigDecimal("30.00")));
		assertThat(version()).as("an unchanged amount is a no-op").isEqualTo(before + 2);

		paymentService.delete(orderId, recorded.payment().id(), "entered twice");
		assertThat(version()).as("after a removal").isEqualTo(before + 3);

		assertThat(auditActions()).containsExactly("PAYMENT_RECORDED", "PAYMENT_UPDATED", "PAYMENT_DELETED");
		assertThat(storedPaymentCount()).isZero();
	}

	@Test
	void leavesNoPaymentNoAuditEntryAndNoNewVersionWhenTheSurroundingTransactionRollsBack() {
		long before = version();

		Throwable thrown = catchThrowable(() -> transaction.executeWithoutResult(status -> {
			paymentService.record(orderId, new PaymentRequest(new BigDecimal("25.00")));
			throw new IllegalStateException("forced rollback");
		}));

		assertThat(thrown).isInstanceOf(IllegalStateException.class);
		assertThat(storedPaymentCount()).isZero();
		assertThat(auditActions()).isEmpty();
		assertThat(version()).isEqualTo(before);
	}

	@Test
	void rollsThePaymentBackWhenTheAuditWriteFails() {
		// Stubbed inside a transaction: the service is a transactional proxy and the stubbing call itself goes through it.
		transaction.executeWithoutResult(status -> doThrow(new IllegalStateException("audit store unavailable"))
				.when(auditService).record(any(), any(), any(AuditAction.class), any(), any(), any()));

		Throwable thrown = catchThrowable(() -> paymentService.record(orderId, new PaymentRequest(new BigDecimal("25.00"))));

		assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining("audit store unavailable");
		assertThat(storedPaymentCount()).as("a payment without its audit entry must not exist").isZero();
		assertThat(version()).isZero();
	}

	@Test
	void keepsTheLoginThatRecordedAPaymentAfterwards() {
		paymentService.record(orderId, new PaymentRequest(new BigDecimal("10.00")));

		Long recordedBy = jdbc.queryForObject("select recorded_by from payment where work_order_id = ?", Long.class, orderId);
		Long accountId = jdbc.queryForObject("select id from user_account where username = ?", Long.class, USERNAME);
		assertThat(recordedBy).isEqualTo(accountId);
	}

	/** Records a payment; returns {@code null} on success or what was thrown. */
	private Throwable pay(CountDownLatch go, String amount) {
		if (go != null) {
			awaitOrFail(go);
		}
		try {
			paymentService.record(orderId, new PaymentRequest(new BigDecimal(amount)));
			return null;
		} catch (RuntimeException e) {
			return e;
		}
	}

	private static Throwable outcomeOf(Future<Throwable> payment) throws Exception {
		Throwable thrown = payment.get(WAIT_SECONDS, TimeUnit.SECONDS);
		return thrown == null ? new Success() : thrown;
	}

	private int storedPaymentCount() {
		return jdbc.queryForObject("select count(*) from payment where work_order_id = ?", Integer.class, orderId);
	}

	private BigDecimal storedPaymentSum() {
		return jdbc.queryForObject("select coalesce(sum(amount), 0) from payment where work_order_id = ?", BigDecimal.class, orderId);
	}

	private long version() {
		return jdbc.queryForObject("select version from work_order where id = ?", Long.class, orderId);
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

	/** Marks an accepted payment in the list of outcomes. */
	private static final class Success extends RuntimeException {

		private static final long serialVersionUID = 1L;

		Success() {
			super("accepted", null, false, false);
		}

	}

}
