package com.epam.carrepair.repository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.money.OrderTotalCalculator;
import com.epam.carrepair.domain.money.PricedLine;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Part;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.dto.LineItemCreateRequest;
import com.epam.carrepair.service.dto.LineItemUpdateRequest;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import com.epam.carrepair.service.workorder.LineItemService;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * AC-3: the stored order total always equals the sum of its line totals. A seeded random sequence of adds, updates and
 * deletes (service and part lines, decimal prices and quantities) runs through the real service, repositories and
 * database; after every step the stored total is compared with a total recomputed from the rows in the database, and the
 * audit entries must form an unbroken chain of old and new totals. Rolled back with the test transaction.
 */
@SpringBootTest
@Transactional
class WorkOrderTotalConsistencyIT {

	private static final long SEED = 20261217L;
	private static final int STEPS = 200;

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
	private JdbcTemplate jdbc;

	private WorkOrder order;
	private final List<Long> serviceIds = new ArrayList<>();
	private final List<Long> partIds = new ArrayList<>();

	@BeforeEach
	void seedAnOrderAndACatalogue() {
		Employee admin = employees.save(TestData.employee().fullName("Ada Admin").role(Role.ADMIN).build());
		Customer customer = customers.save(TestData.customer().build());
		Vehicle vehicle = vehicles.save(TestData.vehicle(customer).build());
		order = TestData.workOrder(customer, vehicle, admin);
		order.setStatus(WorkOrderStatus.IN_PROGRESS);
		order = orders.saveAndFlush(order);
		for (String price : List.of("49.90", "0.01", "19.99", "120.00")) {
			serviceIds.add(services.save(TestData.repairService().code("S-" + price).price(price).build()).getId());
		}
		for (String price : List.of("12.99", "0.99", "3.35", "0.01")) {
			partIds.add(parts.save(TestData.part().sku("P-" + price).salePrice(price).build()).getId());
		}
		when(actor.role()).thenReturn(Role.ADMIN);
		when(actor.employeeId()).thenReturn(admin.getId());
		when(actor.username()).thenReturn("ada");
		when(actor.accountId()).thenReturn(1L);
	}

	@Test
	void keepsTheStoredTotalEqualToTheSumOfTheLineTotalsAfterEveryStepOfASeededSequence() {
		Random random = new Random(SEED);
		List<Long> lineIds = new ArrayList<>();
		int changes = 0;
		BigDecimal previousTotal = new BigDecimal("0.00");

		for (int step = 0; step < STEPS; step++) {
			int choice = lineIds.isEmpty() ? 0 : random.nextInt(10);
			WorkOrderDetailResponse result;
			if (choice < 5) {
				result = add(random);
			} else if (choice < 8) {
				result = update(random, lineIds);
			} else {
				Long id = lineIds.get(random.nextInt(lineIds.size()));
				result = lineItemService.delete(order.getId(), id);
			}
			lineIds = idsOf(order.getId());

			BigDecimal stored = storedTotal();
			assertThat(stored).as("step %d: stored total equals the sum recomputed from the database", step)
					.isEqualByComparingTo(recomputedFromTheDatabase());
			assertThat(stored.scale()).isEqualTo(2);
			assertThat(result.total()).as("step %d: the response carries the stored total", step).isEqualByComparingTo(stored);
			if (stored.compareTo(previousTotal) != 0) {
				changes++;
			}
			previousTotal = stored;
		}

		assertThat(lineIds).isNotEmpty();
		assertThat(changes).isGreaterThan(50);
		assertAnUnbrokenAuditChain(changes);
	}

	@Test
	void keepsTheTotalEqualToTheSumWhenTheLastLineIsDeletedAndWhenNoLineWasEverAdded() {
		assertThat(storedTotal()).isEqualByComparingTo(recomputedFromTheDatabase());

		lineItemService.add(order.getId(), new LineItemCreateRequest(serviceIds.get(0), null, BigDecimal.ONE, null, null));
		Long only = idsOf(order.getId()).get(0);
		lineItemService.delete(order.getId(), only);

		assertThat(storedTotal()).isEqualByComparingTo("0.00");
		assertThat(recomputedFromTheDatabase()).isEqualByComparingTo("0.00");
	}

	private WorkOrderDetailResponse add(Random random) {
		BigDecimal quantity = BigDecimal.valueOf(1 + random.nextInt(5));
		if (random.nextBoolean()) {
			return lineItemService.add(order.getId(),
					new LineItemCreateRequest(serviceIds.get(random.nextInt(serviceIds.size())), null, quantity, null, null));
		}
		// Part quantities have two decimals: 0.01 to 9.99.
		BigDecimal fractional = BigDecimal.valueOf(1 + random.nextInt(999), 2);
		return lineItemService.add(order.getId(),
				new LineItemCreateRequest(null, partIds.get(random.nextInt(partIds.size())), fractional, null, null));
	}

	private WorkOrderDetailResponse update(Random random, List<Long> lineIds) {
		Long id = lineIds.get(random.nextInt(lineIds.size()));
		boolean serviceLine = Boolean.TRUE.equals(jdbc.queryForObject(
				"select service_id is not null from line_item where id = ?", Boolean.class, id));
		BigDecimal quantity = serviceLine ? BigDecimal.valueOf(1 + random.nextInt(5)) : BigDecimal.valueOf(1 + random.nextInt(999), 2);
		BigDecimal override = random.nextInt(4) == 0 ? BigDecimal.valueOf(random.nextInt(20000), 2) : null;
		return lineItemService.update(order.getId(), id, new LineItemUpdateRequest(quantity, override, null));
	}

	private List<Long> idsOf(Long orderId) {
		return jdbc.queryForList("select id from line_item where work_order_id = ? order by id", Long.class, orderId);
	}

	private BigDecimal storedTotal() {
		return jdbc.queryForObject("select total from work_order where id = ?", BigDecimal.class, order.getId());
	}

	/** Reads the rows with JDBC (not through the service or the entities) and sums the rounded line totals. */
	private BigDecimal recomputedFromTheDatabase() {
		List<Map<String, Object>> rows = jdbc.queryForList(
				"select quantity, unit_price from line_item where work_order_id = ?", order.getId());
		return OrderTotalCalculator.total(rows.stream()
				.map(row -> new PricedLine((BigDecimal) row.get("QUANTITY"), (BigDecimal) row.get("UNIT_PRICE"))).toList());
	}

	private void assertAnUnbrokenAuditChain(int expectedEntries) {
		List<Map<String, Object>> entries = jdbc.queryForList(
				"select action, old_value, new_value from audit_log where entity_type = 'WORK_ORDER' and entity_id = ? order by id",
				order.getId());
		assertThat(entries).hasSize(expectedEntries);
		String expectedOld = "0.00";
		for (Map<String, Object> entry : entries) {
			assertThat(entry.get("ACTION")).isEqualTo("TOTAL_CHANGE");
			assertThat(entry.get("OLD_VALUE")).isEqualTo(expectedOld);
			assertThat(entry.get("NEW_VALUE")).isNotEqualTo(expectedOld);
			expectedOld = (String) entry.get("NEW_VALUE");
		}
		assertThat(new BigDecimal(expectedOld)).isEqualByComparingTo(storedTotal());
	}

}
