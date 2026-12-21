package com.epam.carrepair.service.workorder;

import java.math.BigDecimal;
import java.util.List;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.InvalidRequestException;
import com.epam.carrepair.service.dto.DiagnosticNotesRequest;
import com.epam.carrepair.service.dto.StaffWorkOrderDetailResponse;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Rules of {@link DiagnosticsService} without a database: who may write the notes, in which status, and how the text is
 * validated and cleaned. Locking and the HTTP answers are covered by {@code WorkOrderPhotoIT}.
 */
@ExtendWith(MockitoExtension.class)
class DiagnosticsServiceTest {

	private static final long ORDER_ID = 100L;
	private static final long ADMIN_EMPLOYEE_ID = 1L;
	private static final long MECHANIC_ID = 20L;
	private static final long OTHER_MECHANIC_ID = 21L;
	private static final long CUSTOMER_ID = 10L;
	private static final String OLD_NOTES = "Worn brake pads front left";

	@Mock
	private WorkOrderService workOrderService;
	@Mock
	private WorkOrderRepository workOrders;
	@Mock
	private LineItemRepository lineItems;
	@Mock
	private PaymentRepository payments;
	@Mock
	private CurrentActor actor;

	private DiagnosticsService service;
	private WorkOrder order;

	@BeforeEach
	void createServiceAndAnInProgressOrder() {
		WorkOrderAccessPolicy policy = new WorkOrderAccessPolicy(actor);
		WorkOrderDetailAssembler assembler = new WorkOrderDetailAssembler(lineItems, payments, new WorkOrderMapper(), actor);
		service = new DiagnosticsService(workOrderService, policy, new WorkOrderStateMachine(), assembler, workOrders, actor);

		Customer customer = withId(TestData.customer().build(), CUSTOMER_ID);
		Vehicle vehicle = withId(TestData.vehicle(customer).build(), 30L);
		Employee admin = withId(TestData.employee().role(Role.ADMIN).fullName("Ada Admin").build(), ADMIN_EMPLOYEE_ID);
		Employee mechanic = withId(TestData.employee().fullName("Mario Mechanic").build(), MECHANIC_ID);
		order = withId(TestData.workOrder(customer, vehicle, admin), ORDER_ID);
		order.setMechanic(mechanic);
		order.setStatus(WorkOrderStatus.IN_PROGRESS);
		order.setDiagnosticNotes(OLD_NOTES);

		lenient().when(workOrderService.loadForUpdate(ORDER_ID)).thenReturn(order);
		lenient().when(lineItems.findByWorkOrderIdOrderByIdAsc(any())).thenReturn(List.of());
		lenient().when(payments.sumAmountByWorkOrderId(anyLong())).thenReturn(new BigDecimal("0.00"));
		actAsAssignedMechanic();
	}

	@Test
	void letsTheAssignedMechanicReplaceTheNotesAndAnswersWithThemInTheStaffDetail() {
		WorkOrderDetailResponse response = service.updateNotes(ORDER_ID, new DiagnosticNotesRequest("Brake disc scored, replace"));

		assertThat(order.getDiagnosticNotes()).isEqualTo("Brake disc scored, replace");
		assertThat(response).isInstanceOfSatisfying(StaffWorkOrderDetailResponse.class,
				detail -> assertThat(detail.diagnosticNotes()).isEqualTo("Brake disc scored, replace"));
		verify(workOrderService).loadForUpdate(ORDER_ID);
		verify(workOrders).flush();
	}

	@Test
	void letsAnAdminReplaceTheNotesOfAnyOrder() {
		order.setMechanic(null);
		when(actor.role()).thenReturn(Role.ADMIN);

		service.updateNotes(ORDER_ID, new DiagnosticNotesRequest("Checked by the advisor"));

		assertThat(order.getDiagnosticNotes()).isEqualTo("Checked by the advisor");
	}

	@Test
	void acceptsNotesOfExactlyFourThousandCharacters() {
		String longest = "n".repeat(4000);

		service.updateNotes(ORDER_ID, new DiagnosticNotesRequest(longest));

		assertThat(order.getDiagnosticNotes()).hasSize(4000).isEqualTo(longest);
	}

	@Test
	void rejectsNotesLongerThanFourThousandCharactersWith400OnNotesAndKeepsTheOldNotes() {
		assertThatThrownBy(() -> service.updateNotes(ORDER_ID, new DiagnosticNotesRequest("n".repeat(4001))))
				.isInstanceOfSatisfying(InvalidRequestException.class,
						ex -> assertThat(ex.getField()).isEqualTo("notes"));

		assertThat(order.getDiagnosticNotes()).isEqualTo(OLD_NOTES);
		verify(workOrders, never()).flush();
	}

	@Test
	void countsTheLimitAfterRemovingSurroundingWhitespace() {
		String text = "  " + "n".repeat(4000) + "\n\n";

		service.updateNotes(ORDER_ID, new DiagnosticNotesRequest(text));

		assertThat(order.getDiagnosticNotes()).hasSize(4000);
	}

	@Test
	void stripsSurroundingWhitespaceButKeepsLineBreaksInside() {
		service.updateNotes(ORDER_ID, new DiagnosticNotesRequest("\n  Line one\nLine two  \t"));

		assertThat(order.getDiagnosticNotes()).isEqualTo("Line one\nLine two");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "   ", "\n\t "})
	void clearsTheNotesWhenTheTextIsBlankOrMissing(String blank) {
		WorkOrderDetailResponse response = service.updateNotes(ORDER_ID, new DiagnosticNotesRequest(blank));

		assertThat(order.getDiagnosticNotes()).isNull();
		assertThat(response).isInstanceOfSatisfying(StaffWorkOrderDetailResponse.class,
				detail -> assertThat(detail.diagnosticNotes()).isNull());
	}

	@Test
	void clearsTheNotesWhenTheBodyIsMissing() {
		service.updateNotes(ORDER_ID, null);

		assertThat(order.getDiagnosticNotes()).isNull();
	}

	@Test
	void treatsTheSameTextAgainAsANoOp() {
		service.updateNotes(ORDER_ID, new DiagnosticNotesRequest("  " + OLD_NOTES + " "));

		assertThat(order.getDiagnosticNotes()).isEqualTo(OLD_NOTES);
		verify(workOrders, never()).flush();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = WorkOrderStatus.class, names = {"PAID", "CLOSED", "CANCELLED"})
	void rejectsAChangeWith409OnceTheOrderIsPaidClosedOrCancelled(WorkOrderStatus status) {
		order.setStatus(status);

		for (Role role : List.of(Role.ADMIN, Role.MECHANIC)) {
			when(actor.role()).thenReturn(role);
			assertThatThrownBy(() -> service.updateNotes(ORDER_ID, new DiagnosticNotesRequest("Too late")))
					.isInstanceOf(ConflictException.class)
					.hasMessageContaining(status.name());
		}

		assertThat(order.getDiagnosticNotes()).isEqualTo(OLD_NOTES);
		verify(workOrders, never()).flush();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = WorkOrderStatus.class, names = {"APPOINTMENT", "WORK_ORDER", "IN_PROGRESS", "ON_HOLD", "READY"})
	void acceptsAChangeInEveryStatusBeforePaidForAdminAndTheAssignedMechanic(WorkOrderStatus status) {
		order.setStatus(status);

		service.updateNotes(ORDER_ID, new DiagnosticNotesRequest("by the mechanic in " + status));
		assertThat(order.getDiagnosticNotes()).isEqualTo("by the mechanic in " + status);

		when(actor.role()).thenReturn(Role.ADMIN);
		service.updateNotes(ORDER_ID, new DiagnosticNotesRequest("by the admin in " + status));
		assertThat(order.getDiagnosticNotes()).isEqualTo("by the admin in " + status);
	}

	@Test
	void refusesAMechanicTheOrderIsNotAssignedTo() {
		when(actor.employeeId()).thenReturn(OTHER_MECHANIC_ID);

		assertThatThrownBy(() -> service.updateNotes(ORDER_ID, new DiagnosticNotesRequest("Not mine")))
				.isInstanceOf(AccessDeniedException.class)
				.hasMessage("Access is denied");

		assertThat(order.getDiagnosticNotes()).isEqualTo(OLD_NOTES);
	}

	@Test
	void refusesTheCustomerTheOrderWasPlacedUnder() {
		when(actor.role()).thenReturn(Role.CUSTOMER);
		lenient().when(actor.customerId()).thenReturn(CUSTOMER_ID);

		assertThatThrownBy(() -> service.updateNotes(ORDER_ID, new DiagnosticNotesRequest("Customer text")))
				.isInstanceOf(AccessDeniedException.class)
				.hasMessage("Access is denied");

		assertThat(order.getDiagnosticNotes()).isEqualTo(OLD_NOTES);
		verify(workOrders, never()).flush();
	}

	@Test
	void checksAccessBeforeTheStatusSoAnotherMechanicLearnsNothingAboutAClosedOrder() {
		order.setStatus(WorkOrderStatus.CLOSED);
		when(actor.employeeId()).thenReturn(OTHER_MECHANIC_ID);

		assertThatThrownBy(() -> service.updateNotes(ORDER_ID, new DiagnosticNotesRequest("x")))
				.isInstanceOf(AccessDeniedException.class);
	}

	private void actAsAssignedMechanic() {
		lenient().when(actor.role()).thenReturn(Role.MECHANIC);
		lenient().when(actor.employeeId()).thenReturn(MECHANIC_ID);
	}

	private static <T> T withId(T entity, long id) {
		ReflectionTestUtils.setField(entity, "id", id);
		return entity;
	}

}
