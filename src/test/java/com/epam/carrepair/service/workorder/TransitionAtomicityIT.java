package com.epam.carrepair.service.workorder;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.IllegalTransitionException;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.audit.AuditAction;
import com.epam.carrepair.service.audit.AuditService;
import com.epam.carrepair.service.dto.TransitionRequestDto;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * Transitions in real committed transactions (F13). A status change and its audit entry are one unit: when the audit
 * write fails, through a {@code @MockitoSpyBean} on {@link AuditService}, the status, the time stamps and the version
 * are exactly as before. Also the facts that only a commit shows: a committed move bumps the order version once (the
 * status change dirties the row), a refused move changes nothing, and a surrounding transaction that rolls back takes
 * the move with it. Every row this class commits is removed afterwards and no login is created, so
 * {@code AdminBootstrapRunnerIT} is unaffected.
 */
@SpringBootTest
@Timeout(value = 90, unit = TimeUnit.SECONDS)
class TransitionAtomicityIT {

	private static final String PHONE = "+34600999201";
	private static final String VIN = "TRAT2TEST00000001";
	private static final String EMPLOYEE_NAME = "Trans Atomic Admin";
	private static final String USERNAME = "trans-atomic-admin";

	@MockitoBean
	private CurrentActor actor;
	@MockitoSpyBean
	private AuditService auditService;

	@Autowired
	private TransitionService transitionService;
	@Autowired
	private WorkOrderRepository orders;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private JdbcTemplate jdbc;

	private TransactionTemplate transaction;
	private Long orderId;

	@BeforeEach
	void seedAnOrder() {
		transaction = new TransactionTemplate(transactionManager);
		transaction.executeWithoutResult(status -> {
			Employee admin = employees.save(TestData.employee().fullName(EMPLOYEE_NAME).role(Role.ADMIN).build());
			Employee mechanic = employees.save(TestData.employee().fullName("Trans Atomic Mechanic").build());
			Customer customer = customers.save(TestData.customer().fullName("Trans Atomic Customer").phone(PHONE).build());
			Vehicle vehicle = vehicles.save(TestData.vehicle(customer).vin(VIN).licensePlate("TRA-0001").build());
			WorkOrder order = TestData.workOrder(customer, vehicle, admin);
			order.setMechanic(mechanic);
			order.setStatus(WorkOrderStatus.WORK_ORDER);
			orderId = orders.saveAndFlush(order).getId();
			when(actor.role()).thenReturn(Role.ADMIN);
			when(actor.employeeId()).thenReturn(admin.getId());
			when(actor.accountId()).thenReturn(9001L);
			when(actor.username()).thenReturn(USERNAME);
		});
	}

	@AfterEach
	void removeTheCommittedRows() {
		jdbc.update("delete from audit_log where entity_type = 'WORK_ORDER' and entity_id in "
				+ "(select id from work_order where vehicle_id in (select id from vehicle where vin = ?))", VIN);
		jdbc.update("delete from work_order where vehicle_id in (select id from vehicle where vin = ?)", VIN);
		jdbc.update("delete from vehicle where vin = ?", VIN);
		jdbc.update("delete from customer where phone = ?", PHONE);
		jdbc.update("delete from employee where full_name in (?, ?)", EMPLOYEE_NAME, "Trans Atomic Mechanic");
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@CsvSource({"WORK_ORDER, IN_PROGRESS", "WORK_ORDER, CANCELLED", "WORK_ORDER, APPOINTMENT", "IN_PROGRESS, READY",
			"READY, PAID", "PAID, READY"})
	void rollsTheStatusChangeBackWhenTheAuditWriteFails(WorkOrderStatus from, WorkOrderStatus to) {
		setStoredStatus(from);
		long versionBefore = version();
		// Stubbed inside a transaction: the service is a transactional proxy and the stubbing call itself goes through it.
		transaction.executeWithoutResult(status -> doThrow(new IllegalStateException("audit store unavailable"))
				.when(auditService).record(any(), any(), any(AuditAction.class), any(), any(), any()));

		Throwable thrown = catchThrowable(() -> transitionService.transition(orderId, new TransitionRequestDto(to, "Because")));

		assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining("audit store unavailable");
		assertThat(storedStatus()).as("the persisted status is unchanged").isEqualTo(from.name());
		assertThat(startedAt()).as("no time stamp from the failed move").isNull();
		assertThat(readyAt()).isNull();
		assertThat(version()).as("no new version").isEqualTo(versionBefore);
		assertThat(auditCount()).as("no entry for a move that did not happen").isZero();
	}

	@Test
	void keepsTheStatusAndTheTimeStampsOfAnEarlierMoveWhenALaterAuditWriteFails() {
		transitionService.transition(orderId, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, null));
		Instant startedAt = startedAt();
		transaction.executeWithoutResult(status -> doThrow(new IllegalStateException("audit store unavailable"))
				.when(auditService).record(any(), any(), any(AuditAction.class), any(), any(), any()));

		Throwable thrown = catchThrowable(() -> transitionService.transition(orderId, new TransitionRequestDto(WorkOrderStatus.READY, null)));

		assertThat(thrown).isInstanceOf(IllegalStateException.class);
		assertThat(storedStatus()).isEqualTo("IN_PROGRESS");
		assertThat(startedAt()).isEqualTo(startedAt);
		assertThat(readyAt()).isNull();
		assertThat(auditActions()).containsExactly("STATUS_CHANGE");
	}

	@Test
	void takesTheMoveBackWhenTheSurroundingTransactionRollsBack() {
		long versionBefore = version();

		Throwable thrown = catchThrowable(() -> transaction.executeWithoutResult(status -> {
			transitionService.transition(orderId, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, null));
			throw new IllegalStateException("forced rollback");
		}));

		assertThat(thrown).isInstanceOf(IllegalStateException.class);
		assertThat(storedStatus()).isEqualTo("WORK_ORDER");
		assertThat(startedAt()).isNull();
		assertThat(version()).isEqualTo(versionBefore);
		assertThat(auditCount()).isZero();
	}

	@Test
	void commitsTheMoveTheAuditEntryAndOneNewVersionTogether() {
		long versionBefore = version();

		transitionService.transition(orderId, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, "  Go ahead "));

		assertThat(storedStatus()).isEqualTo("IN_PROGRESS");
		assertThat(startedAt()).isNotNull();
		assertThat(version()).as("the status change dirties the row, so the version moves exactly once").isEqualTo(versionBefore + 1);
		List<Map<String, Object>> rows = jdbc.queryForList("select * from audit_log where entity_type = 'WORK_ORDER' and entity_id = ?", orderId);
		assertThat(rows).hasSize(1);
		Map<String, Object> entry = rows.get(0);
		assertThat(entry.get("ACTION")).isEqualTo("STATUS_CHANGE");
		assertThat(entry.get("OLD_VALUE")).isEqualTo("WORK_ORDER");
		assertThat(entry.get("NEW_VALUE")).isEqualTo("IN_PROGRESS");
		assertThat(entry.get("REASON")).isEqualTo("Go ahead");
		assertThat(entry.get("ACTOR_USERNAME")).isEqualTo(USERNAME);
		assertThat(entry.get("OCCURRED_AT")).isNotNull();
	}

	@Test
	void movesTheVersionOncePerCommittedTransitionAndNotAtAllForARefusedOne() {
		long start = version();

		transitionService.transition(orderId, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, null));
		transitionService.transition(orderId, new TransitionRequestDto(WorkOrderStatus.ON_HOLD, "Waiting for parts"));
		transitionService.transition(orderId, new TransitionRequestDto(WorkOrderStatus.IN_PROGRESS, null));
		assertThat(version()).isEqualTo(start + 3);

		Throwable refused = catchThrowable(() -> transitionService.transition(orderId, new TransitionRequestDto(WorkOrderStatus.PAID, null)));

		assertThat(refused).isInstanceOf(IllegalTransitionException.class);
		assertThat(version()).as("a refused move changes nothing").isEqualTo(start + 3);
		assertThat(auditActions()).containsExactly("STATUS_CHANGE", "STATUS_CHANGE", "STATUS_CHANGE");
	}

	@Test
	void writesNoAuditEntryAndChangesNothingWhenTheStateMachineRefuses() {
		long versionBefore = version();

		Throwable thrown = catchThrowable(() -> transitionService.transition(orderId, new TransitionRequestDto(WorkOrderStatus.READY, "x")));

		assertThat(thrown).isInstanceOf(IllegalTransitionException.class);
		assertThat(storedStatus()).isEqualTo("WORK_ORDER");
		assertThat(version()).isEqualTo(versionBefore);
		assertThat(auditCount()).isZero();
	}

	private void setStoredStatus(WorkOrderStatus status) {
		jdbc.update("update work_order set status = ? where id = ?", status.name(), orderId);
	}

	private String storedStatus() {
		return jdbc.queryForObject("select status from work_order where id = ?", String.class, orderId);
	}

	private Instant startedAt() {
		Timestamp stamp = jdbc.queryForObject("select started_at from work_order where id = ?", Timestamp.class, orderId);
		return stamp == null ? null : stamp.toInstant();
	}

	private Instant readyAt() {
		Timestamp stamp = jdbc.queryForObject("select ready_at from work_order where id = ?", Timestamp.class, orderId);
		return stamp == null ? null : stamp.toInstant();
	}

	private long version() {
		return jdbc.queryForObject("select version from work_order where id = ?", Long.class, orderId);
	}

	private int auditCount() {
		return jdbc.queryForObject("select count(*) from audit_log where entity_type = 'WORK_ORDER' and entity_id = ?", Integer.class,
				orderId);
	}

	private List<String> auditActions() {
		return jdbc.queryForList("select action from audit_log where entity_type = 'WORK_ORDER' and entity_id = ? order by id",
				orderId).stream().map(row -> (String) row.get("ACTION")).toList();
	}

}
