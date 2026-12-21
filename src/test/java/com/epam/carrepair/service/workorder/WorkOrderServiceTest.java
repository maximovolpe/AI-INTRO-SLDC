package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.domain.money.Money;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.CustomerService;
import com.epam.carrepair.service.EmployeeService;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.VehicleService;
import com.epam.carrepair.service.dto.CustomerWorkOrderDetailResponse;
import com.epam.carrepair.service.dto.StaffWorkOrderDetailResponse;
import com.epam.carrepair.service.dto.WorkOrderCreateRequest;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import com.epam.carrepair.service.dto.WorkOrderUpdateRequest;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkOrderServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-17T09:30:00Z");
	private static final long ADMIN_EMPLOYEE_ID = 1L;
	private static final long CUSTOMER_ID = 10L;
	private static final long OTHER_CUSTOMER_ID = 11L;
	private static final long VEHICLE_ID = 30L;
	private static final long MECHANIC_ID = 20L;
	private static final long OTHER_MECHANIC_ID = 21L;
	private static final long ORDER_ID = 100L;

	@Mock
	private WorkOrderRepository workOrders;
	@Mock
	private EmployeeRepository employees;
	@Mock
	private CustomerService customerService;
	@Mock
	private VehicleService vehicleService;
	@Mock
	private EmployeeService employeeService;
	@Mock
	private CurrentActor actor;
	@Mock
	private LineItemRepository lineItems;
	@Mock
	private PaymentRepository payments;

	private WorkOrderService service;
	private Customer customer;
	private Vehicle vehicle;
	private Employee advisor;
	private Employee mechanic;

	@BeforeEach
	void createServiceAndFixtures() {
		service = new WorkOrderService(workOrders, employees, customerService, vehicleService, employeeService,
				new WorkOrderAccessPolicy(actor), new WorkOrderDetailAssembler(lineItems, payments, new WorkOrderMapper(), actor),
				new WorkOrderStateMachine(), actor,
				Clock.fixed(NOW, ZoneOffset.UTC));
		lenient().when(payments.sumAmountByWorkOrderId(any())).thenReturn(Money.ZERO);
		customer = withId(TestData.customer().build(), CUSTOMER_ID);
		vehicle = withId(TestData.vehicle(customer).build(), VEHICLE_ID);
		advisor = withId(TestData.employee().role(Role.ADMIN).fullName("Ada Admin").build(), ADMIN_EMPLOYEE_ID);
		mechanic = withId(TestData.employee().fullName("Mario Mechanic").build(), MECHANIC_ID);
	}

	// create

	@Test
	void createsAnAppointmentWithTotalZeroAndTheCallerAsAdvisor() {
		actingAsAdmin();
		givenLockedCustomerAndVehicle();
		when(employeeService.requireActiveMechanic(MECHANIC_ID)).thenReturn(mechanic);
		when(workOrders.saveAndFlush(any(WorkOrder.class))).thenAnswer(call -> saved(call.getArgument(0)));

		WorkOrderDetailResponse response = service.create(
				new WorkOrderCreateRequest(CUSTOMER_ID, VEHICLE_ID, "  Squeaking brakes ", MECHANIC_ID, null));

		ArgumentCaptor<WorkOrder> captor = ArgumentCaptor.forClass(WorkOrder.class);
		verify(workOrders).saveAndFlush(captor.capture());
		WorkOrder order = captor.getValue();
		assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.APPOINTMENT);
		assertThat(order.getTotal()).isEqualByComparingTo("0.00");
		assertThat(order.getTotal().scale()).isEqualTo(2);
		assertThat(order.getCustomer()).isSameAs(customer);
		assertThat(order.getVehicle()).isSameAs(vehicle);
		assertThat(order.getAdvisor()).isSameAs(advisor);
		assertThat(order.getMechanic()).isSameAs(mechanic);
		assertThat(order.getComplaint()).isEqualTo("Squeaking brakes");
		assertThat(order.getIntakeDate()).isEqualTo(NOW);
		assertThat(order.getCreatedAt()).isEqualTo(NOW);
		assertThat(response).isInstanceOf(StaffWorkOrderDetailResponse.class);
		assertThat(response.status()).isEqualTo(WorkOrderStatus.APPOINTMENT);
		assertThat(response.total()).isEqualByComparingTo("0.00");
		assertThat(response.id()).isEqualTo(ORDER_ID);
	}

	@Test
	void takesTheIntakeDateFromTheRequestWhenGivenAndStoresABlankComplaintAndNoMechanicAsNone() {
		actingAsAdmin();
		givenLockedCustomerAndVehicle();
		when(workOrders.saveAndFlush(any(WorkOrder.class))).thenAnswer(call -> saved(call.getArgument(0)));
		Instant intake = Instant.parse("2027-01-05T08:00:00Z");

		service.create(new WorkOrderCreateRequest(CUSTOMER_ID, VEHICLE_ID, "   ", null, intake));

		ArgumentCaptor<WorkOrder> captor = ArgumentCaptor.forClass(WorkOrder.class);
		verify(workOrders).saveAndFlush(captor.capture());
		assertThat(captor.getValue().getIntakeDate()).isEqualTo(intake);
		assertThat(captor.getValue().getComplaint()).isNull();
		assertThat(captor.getValue().getMechanic()).isNull();
		verifyNoInteractions(employeeService);
	}

	@Test
	void rejectsAVehicleThatBelongsToAnotherCustomerAndSavesNothing() {
		actingAsAdmin();
		Customer other = withId(TestData.customer().phone("+34600999000").build(), OTHER_CUSTOMER_ID);
		Vehicle othersVehicle = withId(TestData.vehicle(other).vin("WVWZZZ1JZ3W386752").build(), VEHICLE_ID);
		when(employees.findById(ADMIN_EMPLOYEE_ID)).thenReturn(Optional.of(advisor));
		when(customerService.requireActiveForUpdate(CUSTOMER_ID)).thenReturn(customer);
		when(vehicleService.requireActiveForUpdate(VEHICLE_ID)).thenReturn(othersVehicle);

		assertThatThrownBy(() -> service.create(new WorkOrderCreateRequest(CUSTOMER_ID, VEHICLE_ID, "x", null, null)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("does not belong");
		verify(workOrders, never()).saveAndFlush(any());
	}

	@Test
	void rejectsADeletedVehicleAndSavesNothing() {
		actingAsAdmin();
		when(employees.findById(ADMIN_EMPLOYEE_ID)).thenReturn(Optional.of(advisor));
		when(customerService.requireActiveForUpdate(CUSTOMER_ID)).thenReturn(customer);
		when(vehicleService.requireActiveForUpdate(VEHICLE_ID)).thenThrow(new ConflictException("Vehicle 30 is deleted."));

		assertThatThrownBy(() -> service.create(new WorkOrderCreateRequest(CUSTOMER_ID, VEHICLE_ID, "x", null, null)))
				.isInstanceOf(ConflictException.class)
				.hasMessage("Vehicle 30 is deleted.");
		verify(workOrders, never()).saveAndFlush(any());
	}

	@Test
	void rejectsAnUnknownOrDeletedCustomerAndSavesNothing() {
		actingAsAdmin();
		when(employees.findById(ADMIN_EMPLOYEE_ID)).thenReturn(Optional.of(advisor));
		when(customerService.requireActiveForUpdate(CUSTOMER_ID))
				.thenThrow(ResourceNotFoundException.of("Customer", CUSTOMER_ID));

		assertThatThrownBy(() -> service.create(new WorkOrderCreateRequest(CUSTOMER_ID, VEHICLE_ID, "x", null, null)))
				.isInstanceOf(ResourceNotFoundException.class);

		doThrow(new ConflictException("Customer 10 is deleted.")).when(customerService).requireActiveForUpdate(CUSTOMER_ID);

		assertThatThrownBy(() -> service.create(new WorkOrderCreateRequest(CUSTOMER_ID, VEHICLE_ID, "x", null, null)))
				.isInstanceOf(ConflictException.class);
		verify(workOrders, never()).saveAndFlush(any());
		verifyNoInteractions(vehicleService);
	}

	@Test
	void rejectsAnInactiveOrNonMechanicAssigneeAndSavesNothing() {
		actingAsAdmin();
		givenLockedCustomerAndVehicle();
		when(employeeService.requireActiveMechanic(OTHER_MECHANIC_ID))
				.thenThrow(new ConflictException("Employee 21 is not an active mechanic."));

		assertThatThrownBy(() -> service.create(
				new WorkOrderCreateRequest(CUSTOMER_ID, VEHICLE_ID, "x", OTHER_MECHANIC_ID, null)))
				.isInstanceOf(ConflictException.class)
				.hasMessage("Employee 21 is not an active mechanic.");
		verify(workOrders, never()).saveAndFlush(any());
	}

	@Test
	void rejectsAnUnknownAssigneeAndSavesNothing() {
		actingAsAdmin();
		givenLockedCustomerAndVehicle();
		when(employeeService.requireActiveMechanic(OTHER_MECHANIC_ID))
				.thenThrow(ResourceNotFoundException.of("Employee", OTHER_MECHANIC_ID));

		assertThatThrownBy(() -> service.create(
				new WorkOrderCreateRequest(CUSTOMER_ID, VEHICLE_ID, "x", OTHER_MECHANIC_ID, null)))
				.isInstanceOf(ResourceNotFoundException.class);
		verify(workOrders, never()).saveAndFlush(any());
	}

	@Test
	void refusesToCreateWhenTheCallersAccountHasNoEmployee() {
		lenient().when(actor.role()).thenReturn(Role.ADMIN);
		when(actor.employeeId()).thenReturn(null);

		assertThatThrownBy(() -> service.create(new WorkOrderCreateRequest(CUSTOMER_ID, VEHICLE_ID, "x", null, null)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("not linked to an employee");
		verifyNoInteractions(customerService, vehicleService);
		verify(workOrders, never()).saveAndFlush(any());
	}

	@Test
	void refusesToCreateWhenTheCallersEmployeeNoLongerExists() {
		lenient().when(actor.role()).thenReturn(Role.ADMIN);
		when(actor.employeeId()).thenReturn(ADMIN_EMPLOYEE_ID);
		when(employees.findById(ADMIN_EMPLOYEE_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.create(new WorkOrderCreateRequest(CUSTOMER_ID, VEHICLE_ID, "x", null, null)))
				.isInstanceOf(ConflictException.class);
		verify(workOrders, never()).saveAndFlush(any());
	}

	@ParameterizedTest
	@EnumSource(value = Role.class, names = {"MECHANIC", "CUSTOMER"})
	void refusesToCreateOrUpdateForAnyoneButAnAdmin(Role role) {
		when(actor.role()).thenReturn(role);

		assertThatThrownBy(() -> service.create(new WorkOrderCreateRequest(CUSTOMER_ID, VEHICLE_ID, "x", null, null)))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.update(ORDER_ID, new WorkOrderUpdateRequest("x", null)))
				.isInstanceOf(AccessDeniedException.class);
		verifyNoInteractions(workOrders, customerService, vehicleService, employeeService);
	}

	// get

	@Test
	void returnsTheStaffVariantWithNotesToAnAdminAndToTheAssignedMechanic() {
		WorkOrder order = existingOrder(WorkOrderStatus.IN_PROGRESS);
		order.setDiagnosticNotes("Worn pads");
		when(workOrders.findWithAssociationsById(ORDER_ID)).thenReturn(Optional.of(order));

		actingAsAdmin();
		WorkOrderDetailResponse forAdmin = service.get(ORDER_ID);
		when(actor.role()).thenReturn(Role.MECHANIC);
		when(actor.employeeId()).thenReturn(MECHANIC_ID);
		WorkOrderDetailResponse forMechanic = service.get(ORDER_ID);

		assertThat(forAdmin).isInstanceOf(StaffWorkOrderDetailResponse.class);
		assertThat(((StaffWorkOrderDetailResponse) forAdmin).diagnosticNotes()).isEqualTo("Worn pads");
		assertThat(((StaffWorkOrderDetailResponse) forAdmin).customer().fullName()).isEqualTo("Alice Example");
		assertThat(((StaffWorkOrderDetailResponse) forAdmin).vehicle().licensePlate()).isEqualTo("ABC-1234");
		assertThat(((StaffWorkOrderDetailResponse) forAdmin).mechanic().fullName()).isEqualTo("Mario Mechanic");
		assertThat(forMechanic).isInstanceOf(StaffWorkOrderDetailResponse.class);
	}

	@Test
	void returnsTheCustomerVariantWithoutNotesToTheCustomerTheOrderWasPlacedUnder() {
		WorkOrder order = existingOrder(WorkOrderStatus.IN_PROGRESS);
		order.setDiagnosticNotes("Worn pads");
		when(workOrders.findWithAssociationsById(ORDER_ID)).thenReturn(Optional.of(order));
		when(actor.role()).thenReturn(Role.CUSTOMER);
		when(actor.customerId()).thenReturn(CUSTOMER_ID);

		WorkOrderDetailResponse response = service.get(ORDER_ID);

		assertThat(response).isInstanceOf(CustomerWorkOrderDetailResponse.class);
		CustomerWorkOrderDetailResponse own = (CustomerWorkOrderDetailResponse) response;
		assertThat(own.mechanicName()).isEqualTo("Mario Mechanic");
		assertThat(own.advisorName()).isEqualTo("Ada Admin");
		assertThat(own.total()).isEqualByComparingTo(BigDecimal.ZERO);
		assertThat(CustomerWorkOrderDetailResponse.class.getRecordComponents())
				.extracting(java.lang.reflect.RecordComponent::getName)
				.doesNotContain("diagnosticNotes");
	}

	@Test
	void reportsAnUnknownIdAsNotFoundForAnAdminAndAsTheSameDenialForEveryoneElse() {
		when(workOrders.findWithAssociationsById(ORDER_ID)).thenReturn(Optional.empty());

		when(actor.role()).thenReturn(Role.ADMIN);
		assertThatThrownBy(() -> service.get(ORDER_ID)).isInstanceOf(ResourceNotFoundException.class);

		when(actor.role()).thenReturn(Role.MECHANIC);
		assertThatThrownBy(() -> service.get(ORDER_ID)).isInstanceOf(AccessDeniedException.class);

		when(actor.role()).thenReturn(Role.CUSTOMER);
		assertThatThrownBy(() -> service.get(ORDER_ID)).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void deniesAnOrderTheCallerMayNotSee() {
		when(workOrders.findWithAssociationsById(ORDER_ID)).thenReturn(Optional.of(existingOrder(WorkOrderStatus.WORK_ORDER)));
		when(actor.role()).thenReturn(Role.MECHANIC);
		when(actor.employeeId()).thenReturn(OTHER_MECHANIC_ID);

		assertThatThrownBy(() -> service.get(ORDER_ID)).isInstanceOf(AccessDeniedException.class);

		when(actor.role()).thenReturn(Role.CUSTOMER);
		when(actor.customerId()).thenReturn(OTHER_CUSTOMER_ID);

		assertThatThrownBy(() -> service.get(ORDER_ID)).isInstanceOf(AccessDeniedException.class);
	}

	// update

	@Test
	void replacesTheComplaintAndTheMechanicAndNeverTouchesTheCustomerOrVehicle() {
		actingAsAdmin();
		WorkOrder order = existingOrder(WorkOrderStatus.WORK_ORDER);
		Employee other = withId(TestData.employee().fullName("Olga Other").build(), OTHER_MECHANIC_ID);
		when(workOrders.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));
		when(employeeService.requireActiveMechanic(OTHER_MECHANIC_ID)).thenReturn(other);

		WorkOrderDetailResponse response = service.update(ORDER_ID, new WorkOrderUpdateRequest("  New complaint ", OTHER_MECHANIC_ID));

		assertThat(order.getComplaint()).isEqualTo("New complaint");
		assertThat(order.getMechanic()).isSameAs(other);
		assertThat(order.getCustomer()).isSameAs(customer);
		assertThat(order.getVehicle()).isSameAs(vehicle);
		assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.WORK_ORDER);
		assertThat(((StaffWorkOrderDetailResponse) response).mechanic().fullName()).isEqualTo("Olga Other");
		verify(workOrders).flush();
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"READY", "PAID", "CLOSED", "CANCELLED"})
	void rejectsAnUpdateOnceTheOrderIsReadyOrLater(WorkOrderStatus status) {
		actingAsAdmin();
		WorkOrder order = existingOrder(status);
		when(workOrders.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));

		assertThatThrownBy(() -> service.update(ORDER_ID, new WorkOrderUpdateRequest("Changed", MECHANIC_ID)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining(status.name());
		assertThat(order.getComplaint()).isEqualTo("Strange noise when braking");
		verify(workOrders, never()).flush();
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"APPOINTMENT", "WORK_ORDER", "IN_PROGRESS", "ON_HOLD"})
	void acceptsAnUpdateInEveryStatusBeforeReady(WorkOrderStatus status) {
		actingAsAdmin();
		WorkOrder order = existingOrder(status);
		when(workOrders.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));

		service.update(ORDER_ID, new WorkOrderUpdateRequest("Changed", MECHANIC_ID));

		assertThat(order.getComplaint()).isEqualTo("Changed");
	}

	@Test
	void doesNotRevalidateTheMechanicWhenTheAssignmentIsUnchanged() {
		actingAsAdmin();
		WorkOrder order = existingOrder(WorkOrderStatus.IN_PROGRESS);
		mechanic.setActive(false);
		when(workOrders.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));

		service.update(ORDER_ID, new WorkOrderUpdateRequest("Only the complaint changes", MECHANIC_ID));

		assertThat(order.getComplaint()).isEqualTo("Only the complaint changes");
		assertThat(order.getMechanic()).isSameAs(mechanic);
		verifyNoInteractions(employeeService);
	}

	@Test
	void rejectsAnInactiveOrNonMechanicNewAssigneeAndChangesNothing() {
		actingAsAdmin();
		WorkOrder order = existingOrder(WorkOrderStatus.WORK_ORDER);
		when(workOrders.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));
		when(employeeService.requireActiveMechanic(OTHER_MECHANIC_ID))
				.thenThrow(new ConflictException("Employee 21 is not an active mechanic."));

		assertThatThrownBy(() -> service.update(ORDER_ID, new WorkOrderUpdateRequest("Changed", OTHER_MECHANIC_ID)))
				.isInstanceOf(ConflictException.class);
		assertThat(order.getComplaint()).isEqualTo("Strange noise when braking");
		assertThat(order.getMechanic()).isSameAs(mechanic);
	}

	@Test
	void letsAnAppointmentLoseItsMechanicAndItsComplaint() {
		actingAsAdmin();
		WorkOrder order = existingOrder(WorkOrderStatus.APPOINTMENT);
		when(workOrders.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));

		service.update(ORDER_ID, new WorkOrderUpdateRequest(null, null));

		assertThat(order.getMechanic()).isNull();
		assertThat(order.getComplaint()).isNull();
	}

	@Test
	void keepsAnOrderThatHasLeftAppointmentFromLosingItsMechanicOrItsComplaint() {
		actingAsAdmin();
		WorkOrder order = existingOrder(WorkOrderStatus.WORK_ORDER);
		when(workOrders.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));

		assertThatThrownBy(() -> service.update(ORDER_ID, new WorkOrderUpdateRequest("Still here", null)))
				.isInstanceOf(ConflictException.class);
		assertThatThrownBy(() -> service.update(ORDER_ID, new WorkOrderUpdateRequest("  ", MECHANIC_ID)))
				.isInstanceOf(ConflictException.class);

		assertThat(order.getMechanic()).isSameAs(mechanic);
		assertThat(order.getComplaint()).isEqualTo("Strange noise when braking");
		verify(workOrders, never()).flush();
	}

	@Test
	void reportsAnUnknownOrderOnUpdateAsNotFound() {
		actingAsAdmin();
		when(workOrders.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.update(ORDER_ID, new WorkOrderUpdateRequest("x", null)))
				.isInstanceOf(ResourceNotFoundException.class);
	}

	// loadForUpdate

	@Test
	void loadsThroughTheLockingQueryAndAppliesTheReadRule() {
		WorkOrder order = existingOrder(WorkOrderStatus.IN_PROGRESS);
		when(workOrders.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));
		when(actor.role()).thenReturn(Role.MECHANIC);
		when(actor.employeeId()).thenReturn(MECHANIC_ID);

		assertThat(service.loadForUpdate(ORDER_ID)).isSameAs(order);

		when(actor.employeeId()).thenReturn(OTHER_MECHANIC_ID);

		assertThatThrownBy(() -> service.loadForUpdate(ORDER_ID)).isInstanceOf(AccessDeniedException.class);
		verify(workOrders, never()).findById(any());
		verify(workOrders, never()).findWithAssociationsById(any());
	}

	@Test
	void givesAnUnknownIdOnLoadForUpdateTheSameAnswersAsOnRead() {
		when(workOrders.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.empty());

		when(actor.role()).thenReturn(Role.ADMIN);
		assertThatThrownBy(() -> service.loadForUpdate(ORDER_ID)).isInstanceOf(ResourceNotFoundException.class);

		when(actor.role()).thenReturn(Role.MECHANIC);
		assertThatThrownBy(() -> service.loadForUpdate(ORDER_ID)).isInstanceOf(AccessDeniedException.class);
	}

	private void actingAsAdmin() {
		lenient().when(actor.role()).thenReturn(Role.ADMIN);
		lenient().when(actor.employeeId()).thenReturn(ADMIN_EMPLOYEE_ID);
	}

	private void givenLockedCustomerAndVehicle() {
		when(employees.findById(ADMIN_EMPLOYEE_ID)).thenReturn(Optional.of(advisor));
		when(customerService.requireActiveForUpdate(CUSTOMER_ID)).thenReturn(customer);
		when(vehicleService.requireActiveForUpdate(VEHICLE_ID)).thenReturn(vehicle);
	}

	private WorkOrder existingOrder(WorkOrderStatus status) {
		WorkOrder order = TestData.workOrder(customer, vehicle, advisor);
		order.setMechanic(mechanic);
		order.setStatus(status);
		ReflectionTestUtils.setField(order, "id", ORDER_ID);
		return order;
	}

	private static WorkOrder saved(WorkOrder order) {
		ReflectionTestUtils.setField(order, "id", ORDER_ID);
		return order;
	}

	private static <T> T withId(T entity, long id) {
		ReflectionTestUtils.setField(entity, "id", id);
		return entity;
	}

}
