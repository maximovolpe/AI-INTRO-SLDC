package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Part;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.PartRepository;
import com.epam.carrepair.repository.RepairServiceRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.dto.LineItemCreateRequest;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Two line item changes on one order from two threads, in real committed transactions. The second change must wait for
 * the first (the order row is locked), then recompute from the first one's committed lines, so no line and no part of
 * the total is lost and the audit chain stays unbroken. Rows are removed afterwards; no login is committed (the caller
 * is a stubbed {@link CurrentActor}), so {@code AdminBootstrapRunnerIT} is unaffected. Every wait is bounded.
 */
@SpringBootTest
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LineItemConcurrencyIT {

	private static final long WAIT_SECONDS = 10;

	/** How long the second thread is observed while it should be waiting for the first. */
	private static final long BLOCKED_OBSERVATION_MILLIS = 500;

	private static final String PHONE = "+34600888101";
	private static final String VIN = "LINE2TEST00000001";
	private static final String EMPLOYEE_NAME = "Line Lock Admin";
	private static final String SERVICE_CODE = "LCK-SVC";
	private static final String PART_SKU = "LCK-PRT";

	@MockitoBean
	private CurrentActor actor;

	@Autowired
	private LineItemService lineItemService;
	@Autowired
	private WorkOrderRepository orders;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private RepairServiceRepository services;
	@Autowired
	private PartRepository parts;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private JdbcTemplate jdbc;

	private TransactionTemplate transaction;
	private ExecutorService executor;
	private Long orderId;
	private Long serviceId;
	private Long partId;

	@BeforeEach
	void seedAnOrderAndTheCatalogue() {
		transaction = new TransactionTemplate(transactionManager);
		executor = Executors.newFixedThreadPool(2);
		transaction.executeWithoutResult(status -> {
			Employee admin = employees.save(TestData.employee().fullName(EMPLOYEE_NAME).role(Role.ADMIN).build());
			Customer customer = customers.save(TestData.customer().fullName("Line Lock Customer").phone(PHONE).build());
			Vehicle vehicle = vehicles.save(TestData.vehicle(customer).vin(VIN).licensePlate("LCK-0003").build());
			WorkOrder order = TestData.workOrder(customer, vehicle, admin);
			order.setStatus(WorkOrderStatus.IN_PROGRESS);
			orderId = orders.saveAndFlush(order).getId();
			RepairService service = services.save(TestData.repairService().code(SERVICE_CODE).price("49.90").build());
			Part part = parts.save(TestData.part().sku(PART_SKU).salePrice("12.99").build());
			serviceId = service.getId();
			partId = part.getId();
			when(actor.role()).thenReturn(Role.ADMIN);
			when(actor.employeeId()).thenReturn(admin.getId());
			when(actor.username()).thenReturn("line-lock-admin");
			when(actor.accountId()).thenReturn(1L);
		});
	}

	@AfterEach
	void removeTheCommittedRows() {
		executor.shutdownNow();
		String orderIds = "select id from work_order where vehicle_id in (select id from vehicle where vin = ?)";
		jdbc.update("delete from audit_log where entity_type = 'WORK_ORDER' and entity_id in (" + orderIds + ")", VIN);
		jdbc.update("delete from line_item where work_order_id in (" + orderIds + ")", VIN);
		jdbc.update("delete from work_order where vehicle_id in (select id from vehicle where vin = ?)", VIN);
		jdbc.update("delete from vehicle where vin = ?", VIN);
		jdbc.update("delete from customer where phone = ?", PHONE);
		jdbc.update("delete from employee where full_name = ?", EMPLOYEE_NAME);
		jdbc.update("delete from repair_service where code = ?", SERVICE_CODE);
		jdbc.update("delete from part where sku = ?", PART_SKU);
	}

	@Test
	void keepsBothLinesAndAnExactTotalWhenTwoThreadsAddAtTheSameTime() throws Exception {
		CountDownLatch go = new CountDownLatch(1);
		Future<?> a = executor.submit(() -> {
			awaitOrFail(go);
			lineItemService.add(orderId, new LineItemCreateRequest(serviceId, null, new BigDecimal("2"), null, null));
		});
		Future<?> b = executor.submit(() -> {
			awaitOrFail(go);
			lineItemService.add(orderId, new LineItemCreateRequest(null, partId, new BigDecimal("1.5"), null, null));
		});
		go.countDown();
		a.get(WAIT_SECONDS, TimeUnit.SECONDS);
		b.get(WAIT_SECONDS, TimeUnit.SECONDS);

		// 2 x 49.90 + 1.50 x 12.99 (= 19.485 -> 19.49) = 119.29
		assertThat(count("select count(*) from line_item where work_order_id = ?")).isEqualTo(2);
		assertThat(storedTotal()).isEqualByComparingTo("119.29");
		assertThat(sumOfStoredLineTotals()).isEqualByComparingTo(storedTotal());
		assertAnUnbrokenAuditChain(2, "119.29");
		assertThat(version()).as("one version per change").isEqualTo(2L);
	}

	@Test
	void makesTheSecondChangeWaitForTheFirstAndRecomputeFromItsCommittedLines() throws Exception {
		CountDownLatch aHasAdded = new CountDownLatch(1);
		CountDownLatch releaseA = new CountDownLatch(1);
		CountDownLatch bHasAdded = new CountDownLatch(1);

		Future<?> a = executor.submit(() -> transaction.executeWithoutResult(status -> {
			lineItemService.add(orderId, new LineItemCreateRequest(serviceId, null, BigDecimal.ONE, null, null));
			aHasAdded.countDown();
			awaitOrFail(releaseA);
		}));
		assertThat(aHasAdded.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("A added its line").isTrue();

		Future<?> b = executor.submit(() -> {
			lineItemService.add(orderId, new LineItemCreateRequest(null, partId, BigDecimal.ONE, null, null));
			bHasAdded.countDown();
		});

		assertThat(bHasAdded.await(BLOCKED_OBSERVATION_MILLIS, TimeUnit.MILLISECONDS))
				.as("the second change must wait while the first transaction holds the order lock").isFalse();
		assertThat(b.isDone()).isFalse();

		releaseA.countDown();
		a.get(WAIT_SECONDS, TimeUnit.SECONDS);
		b.get(WAIT_SECONDS, TimeUnit.SECONDS);

		assertThat(storedTotal()).isEqualByComparingTo("62.89");
		assertAnUnbrokenAuditChain(2, "62.89");
		List<Map<String, Object>> entries = jdbc.queryForList(
				"select old_value, new_value from audit_log where entity_type = 'WORK_ORDER' and entity_id = ? order by id", orderId);
		assertThat(entries.get(1).get("OLD_VALUE")).as("B started from A's committed total").isEqualTo("49.90");
	}

	@Test
	void movesTheVersionOnACommittedChangeThatLeavesTheTotalAsItIs() {
		long before = version();

		lineItemService.add(orderId, new LineItemCreateRequest(serviceId, null, BigDecimal.ONE, new BigDecimal("0.00"), null));

		assertThat(storedTotal()).isEqualByComparingTo("0.00");
		assertThat(version()).isEqualTo(before + 1);
		assertThat(count("select count(*) from audit_log where entity_type = 'WORK_ORDER' and entity_id = ?")).isZero();
	}

	@Test
	void leavesNoLineAndNoAuditEntryWhenTheSurroundingTransactionRollsBack() {
		assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> transaction.executeWithoutResult(status -> {
			lineItemService.add(orderId, new LineItemCreateRequest(serviceId, null, BigDecimal.ONE, null, null));
			throw new IllegalStateException("forced rollback");
		}))).isInstanceOf(IllegalStateException.class);

		assertThat(count("select count(*) from line_item where work_order_id = ?")).isZero();
		assertThat(count("select count(*) from audit_log where entity_type = 'WORK_ORDER' and entity_id = ?")).isZero();
		assertThat(storedTotal()).isEqualByComparingTo("0.00");
		assertThat(version()).isZero();
	}

	private void assertAnUnbrokenAuditChain(int expectedEntries, String finalTotal) {
		List<Map<String, Object>> entries = jdbc.queryForList(
				"select action, old_value, new_value from audit_log where entity_type = 'WORK_ORDER' and entity_id = ? order by id",
				orderId);
		assertThat(entries).hasSize(expectedEntries);
		String expectedOld = "0.00";
		for (Map<String, Object> entry : entries) {
			assertThat(entry.get("ACTION")).isEqualTo("TOTAL_CHANGE");
			assertThat(entry.get("OLD_VALUE")).isEqualTo(expectedOld);
			expectedOld = (String) entry.get("NEW_VALUE");
		}
		assertThat(expectedOld).isEqualTo(finalTotal);
	}

	private int count(String sql) {
		return jdbc.queryForObject(sql, Integer.class, orderId);
	}

	private BigDecimal storedTotal() {
		return jdbc.queryForObject("select total from work_order where id = ?", BigDecimal.class, orderId);
	}

	private long version() {
		return jdbc.queryForObject("select version from work_order where id = ?", Long.class, orderId);
	}

	private BigDecimal sumOfStoredLineTotals() {
		return jdbc.queryForObject(
				"select coalesce(sum(round(quantity * unit_price, 2)), 0) from line_item where work_order_id = ?",
				BigDecimal.class, orderId);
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
