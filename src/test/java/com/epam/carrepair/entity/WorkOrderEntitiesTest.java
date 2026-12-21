package com.epam.carrepair.entity;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Invariants of the work-order aggregate entities that need no database. */
class WorkOrderEntitiesTest {

	private final Customer customer = TestData.customer().build();

	private final Vehicle vehicle = TestData.vehicle(customer).build();

	private final Employee advisor = TestData.employee().role(Role.ADMIN).build();

	private final WorkOrder order = TestData.workOrder(customer, vehicle, advisor);

	@Test
	void startsAsAnAppointmentWithAZeroTotalAndTheCreationTimeAsIntakeDate() {
		assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.APPOINTMENT);
		assertThat(order.getTotal()).isEqualByComparingTo("0.00");
		assertThat(order.getTotal().scale()).isEqualTo(2);
		assertThat(order.getIntakeDate()).isEqualTo(TestData.NOW);
		assertThat(order.getCreatedAt()).isEqualTo(TestData.NOW);
		assertThat(order.getMechanic()).isNull();
	}

	@Test
	void requiresCustomerVehicleAdvisorAndCreationTime() {
		assertThatThrownBy(() -> new WorkOrder(null, vehicle, advisor, TestData.NOW))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new WorkOrder(customer, null, advisor, TestData.NOW))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new WorkOrder(customer, vehicle, null, TestData.NOW))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new WorkOrder(customer, vehicle, advisor, null))
				.isInstanceOf(NullPointerException.class);
	}

	@Test
	void hasNoWayToChangeTheCustomer() {
		assertThat(Arrays.stream(WorkOrder.class.getDeclaredMethods()).map(Method::getName))
				.doesNotContain("setCustomer");
	}

	@Test
	void scalesTheTotalToTwoDecimalsHalfUp() {
		order.setTotal(new BigDecimal("10.005"));

		assertThat(order.getTotal()).isEqualTo(new BigDecimal("10.01"));
	}

	@Test
	void rejectsANegativeTotal() {
		assertThatThrownBy(() -> order.setTotal(new BigDecimal("-0.01"))).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void scalesLineQuantityAndUnitPriceToTwoDecimals() {
		RepairService service = TestData.repairService().build();

		LineItem line = TestData.serviceLine(order, service, "2", "19.9");

		assertThat(line.getQuantity()).isEqualTo(new BigDecimal("2.00"));
		assertThat(line.getUnitPrice()).isEqualTo(new BigDecimal("19.90"));
		assertThat(line.isServiceLine()).isTrue();
	}

	@Test
	void buildsAPartLineWithoutAService() {
		LineItem line = TestData.partLine(order, TestData.part().build(), "0.5", "12.99");

		assertThat(line.isServiceLine()).isFalse();
		assertThat(line.getService()).isNull();
		assertThat(line.getPart()).isNotNull();
	}

	@Test
	void rejectsALineWithoutItsCatalogueEntry() {
		assertThatThrownBy(() -> LineItem.forService(order, null, BigDecimal.ONE, BigDecimal.ONE, null, TestData.NOW))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> LineItem.forPart(order, null, BigDecimal.ONE, BigDecimal.ONE, null, TestData.NOW))
				.isInstanceOf(NullPointerException.class);
	}

	@Test
	void rejectsANonPositiveLineQuantityAndANegativeUnitPrice() {
		Part part = TestData.part().build();

		assertThatThrownBy(() -> TestData.partLine(order, part, "0", "1.00")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> TestData.partLine(order, part, "0.004", "1.00"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> TestData.partLine(order, part, "-1", "1.00"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> TestData.partLine(order, part, "1", "-0.01"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void acceptsAFreeLine() {
		LineItem line = TestData.partLine(order, TestData.part().build(), "1", "0");

		assertThat(line.getUnitPrice()).isEqualTo(new BigDecimal("0.00"));
	}

	@Test
	void rejectsANonPositivePaymentAmount() {
		UserAccount account = TestData.accountFor(advisor, "advisor1");

		assertThatThrownBy(() -> TestData.payment(order, "0", account)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> TestData.payment(order, "-5.00", account)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> TestData.payment(order, "0.004", account))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void scalesAPaymentAmountAndKeepsItPositiveWhenUpdated() {
		Payment payment = TestData.payment(order, "10", TestData.accountFor(advisor, "advisor1"));

		assertThat(payment.getAmount()).isEqualTo(new BigDecimal("10.00"));
		assertThatThrownBy(() -> payment.setAmount(BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
		payment.setAmount(new BigDecimal("0.005"));
		assertThat(payment.getAmount()).isEqualTo(new BigDecimal("0.01"));
	}

	@Test
	void auditLogEntryExposesNoMutators() {
		List<Method> mutators = Arrays.stream(AuditLogEntry.class.getDeclaredMethods())
				.filter(method -> !Modifier.isPrivate(method.getModifiers()))
				.filter(method -> !method.isSynthetic())
				.filter(method -> !method.getName().startsWith("get"))
				.toList();

		assertThat(mutators).isEmpty();
	}

	@Test
	void auditLogEntryHasNoPublicNoArgumentConstructorAndKeepsAllFieldsPrivate() {
		assertThat(Arrays.stream(AuditLogEntry.class.getDeclaredConstructors())
				.filter(constructor -> constructor.getParameterCount() == 0)
				.allMatch(constructor -> Modifier.isProtected(constructor.getModifiers()))).isTrue();
		assertThat(Arrays.stream(AuditLogEntry.class.getDeclaredFields())
				.allMatch(field -> Modifier.isPrivate(field.getModifiers()))).isTrue();
	}

	@Test
	void auditLogEntryRequiresActorTimeEntityAndAction() {
		assertThatThrownBy(() -> new AuditLogEntry(null, null, TestData.NOW, "WORK_ORDER", 1L, "X", null, null, null))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new AuditLogEntry("a", null, null, "WORK_ORDER", 1L, "X", null, null, null))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new AuditLogEntry("a", null, TestData.NOW, null, 1L, "X", null, null, null))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new AuditLogEntry("a", null, TestData.NOW, "WORK_ORDER", null, "X", null, null, null))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new AuditLogEntry("a", null, TestData.NOW, "WORK_ORDER", 1L, null, null, null, null))
				.isInstanceOf(NullPointerException.class);
	}

}
