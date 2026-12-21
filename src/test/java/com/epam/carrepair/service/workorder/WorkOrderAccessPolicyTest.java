package com.epam.carrepair.service.workorder;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;

/** The role x relationship matrix of the object-level rules, with no Spring context. */
@ExtendWith(MockitoExtension.class)
class WorkOrderAccessPolicyTest {

	private static final long ORDER_CUSTOMER_ID = 10L;
	private static final long OTHER_CUSTOMER_ID = 11L;
	private static final long ASSIGNED_MECHANIC_ID = 20L;
	private static final long OTHER_MECHANIC_ID = 21L;
	private static final long ADMIN_EMPLOYEE_ID = 1L;

	@Mock
	private CurrentActor actor;

	private WorkOrderAccessPolicy policy;
	private Customer orderCustomer;
	private Customer otherCustomer;
	private Employee assignedMechanic;
	private Employee advisor;

	@BeforeEach
	void createPolicyAndFixtures() {
		policy = new WorkOrderAccessPolicy(actor);
		orderCustomer = withId(TestData.customer().build(), ORDER_CUSTOMER_ID);
		otherCustomer = withId(TestData.customer().phone("+34600999000").build(), OTHER_CUSTOMER_ID);
		assignedMechanic = withId(TestData.employee().build(), ASSIGNED_MECHANIC_ID);
		advisor = withId(TestData.employee().role(Role.ADMIN).fullName("Ada Admin").build(), ADMIN_EMPLOYEE_ID);
	}

	// ADMIN

	@Test
	void letsAnAdminReadAndModifyAnAssignedAndAnUnassignedOrder() {
		actingAs(Role.ADMIN, ADMIN_EMPLOYEE_ID, null);

		for (WorkOrder order : new WorkOrder[] {assignedOrder(), unassignedOrder()}) {
			assertThat(policy.canRead(order)).isTrue();
			assertThat(policy.canModify(order)).isTrue();
			assertThatCode(() -> policy.assertCanRead(order)).doesNotThrowAnyException();
			assertThatCode(() -> policy.assertCanModify(order)).doesNotThrowAnyException();
		}
	}

	// MECHANIC

	@Test
	void letsTheAssignedMechanicReadAndModifyTheOrder() {
		actingAs(Role.MECHANIC, ASSIGNED_MECHANIC_ID, null);
		WorkOrder order = assignedOrder();

		assertThat(policy.canRead(order)).isTrue();
		assertThat(policy.canModify(order)).isTrue();
		assertThatCode(() -> policy.assertCanRead(order)).doesNotThrowAnyException();
		assertThatCode(() -> policy.assertCanModify(order)).doesNotThrowAnyException();
	}

	@Test
	void deniesAMechanicWhoIsNotTheAssignedOne() {
		actingAs(Role.MECHANIC, OTHER_MECHANIC_ID, null);
		WorkOrder order = assignedOrder();

		assertThat(policy.canRead(order)).isFalse();
		assertThat(policy.canModify(order)).isFalse();
		assertThatThrownBy(() -> policy.assertCanRead(order)).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> policy.assertCanModify(order)).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void deniesAnyMechanicTheOrderThatHasNoMechanicAssigned() {
		actingAs(Role.MECHANIC, ASSIGNED_MECHANIC_ID, null);
		WorkOrder order = unassignedOrder();

		assertThat(policy.canRead(order)).isFalse();
		assertThat(policy.canModify(order)).isFalse();
		assertThatThrownBy(() -> policy.assertCanRead(order)).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> policy.assertCanModify(order)).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void deniesAMechanicTokenThatCarriesNoEmployeeId() {
		actingAs(Role.MECHANIC, null, null);

		assertThat(policy.canRead(assignedOrder())).isFalse();
		assertThat(policy.canModify(assignedOrder())).isFalse();
		assertThat(policy.canRead(unassignedOrder())).isFalse();
	}

	// CUSTOMER

	@Test
	void letsTheCustomerTheOrderWasPlacedUnderReadItButNeverModifyIt() {
		actingAs(Role.CUSTOMER, null, ORDER_CUSTOMER_ID);
		WorkOrder order = assignedOrder();

		assertThat(policy.canRead(order)).isTrue();
		assertThat(policy.canModify(order)).isFalse();
		assertThatCode(() -> policy.assertCanRead(order)).doesNotThrowAnyException();
		assertThatThrownBy(() -> policy.assertCanModify(order)).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void deniesAnotherCustomerTheOrder() {
		actingAs(Role.CUSTOMER, null, OTHER_CUSTOMER_ID);
		WorkOrder order = assignedOrder();

		assertThat(policy.canRead(order)).isFalse();
		assertThat(policy.canModify(order)).isFalse();
		assertThatThrownBy(() -> policy.assertCanRead(order)).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> policy.assertCanModify(order)).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void deniesTheCustomerWhoOwnsTheVehicleNowButWasNotTheCustomerOfTheOrder() {
		Vehicle vehicle = TestData.vehicle(orderCustomer).build();
		WorkOrder order = new WorkOrder(orderCustomer, vehicle, advisor, TestData.NOW);
		vehicle.setCustomer(otherCustomer);
		actingAs(Role.CUSTOMER, null, OTHER_CUSTOMER_ID);

		assertThat(policy.canRead(order)).isFalse();
		assertThatThrownBy(() -> policy.assertCanRead(order)).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void keepsTheOrderReadableForTheFormerOwnerWhoseNameItWasPlacedUnder() {
		Vehicle vehicle = TestData.vehicle(orderCustomer).build();
		WorkOrder order = new WorkOrder(orderCustomer, vehicle, advisor, TestData.NOW);
		vehicle.setCustomer(otherCustomer);
		actingAs(Role.CUSTOMER, null, ORDER_CUSTOMER_ID);

		assertThat(policy.canRead(order)).isTrue();
		assertThat(policy.canModify(order)).isFalse();
	}

	@Test
	void deniesACustomerTokenThatCarriesNoCustomerId() {
		actingAs(Role.CUSTOMER, null, null);

		assertThat(policy.canRead(assignedOrder())).isFalse();
		assertThat(policy.canModify(assignedOrder())).isFalse();
	}

	// uniform denial

	@Test
	void givesEveryDenialTheSameExceptionSoTheReasonIsNotRevealed() {
		actingAs(Role.CUSTOMER, null, OTHER_CUSTOMER_ID);
		AccessDeniedException customerDenial = catchDenial(() -> policy.assertCanRead(assignedOrder()));
		actingAs(Role.MECHANIC, OTHER_MECHANIC_ID, null);
		AccessDeniedException mechanicDenial = catchDenial(() -> policy.assertCanRead(assignedOrder()));
		AccessDeniedException unassignedDenial = catchDenial(() -> policy.assertCanRead(unassignedOrder()));

		assertThat(customerDenial.getMessage()).isEqualTo(mechanicDenial.getMessage())
				.isEqualTo(unassignedDenial.getMessage())
				.isEqualTo(WorkOrderAccessPolicy.denied().getMessage());
	}

	private WorkOrder assignedOrder() {
		WorkOrder order = unassignedOrder();
		order.setMechanic(assignedMechanic);
		return order;
	}

	private WorkOrder unassignedOrder() {
		Vehicle vehicle = TestData.vehicle(orderCustomer).build();
		return new WorkOrder(orderCustomer, vehicle, advisor, TestData.NOW);
	}

	private void actingAs(Role role, Long employeeId, Long customerId) {
		lenient().when(actor.role()).thenReturn(role);
		lenient().when(actor.employeeId()).thenReturn(employeeId);
		lenient().when(actor.customerId()).thenReturn(customerId);
	}

	private static AccessDeniedException catchDenial(Runnable action) {
		try {
			action.run();
		}
		catch (AccessDeniedException e) {
			return e;
		}
		throw new AssertionError("Expected an AccessDeniedException");
	}

	private static <T> T withId(T entity, long id) {
		ReflectionTestUtils.setField(entity, "id", id);
		return entity;
	}

}
