package com.epam.carrepair.service.workorder;

import java.time.Instant;
import java.util.List;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.VehicleService;
import com.epam.carrepair.service.dto.CustomerWorkOrderResponse;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.StaffWorkOrderResponse;
import com.epam.carrepair.service.dto.WorkOrderFilter;
import com.epam.carrepair.service.dto.WorkOrderResponse;
import com.epam.carrepair.support.TestData;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.when;

/**
 * The service's own decisions: which visibility predicate it builds for each role, that filters are added to it and never
 * replace it, how the history endpoints are guarded and how the page is mapped. The predicates are evaluated against
 * mocked Criteria objects here (what they compare with which value); that they select the right rows is proven against
 * a real database in {@code WorkOrderSpecificationsIT} and {@code WorkOrderListIT}.
 */
@ExtendWith(MockitoExtension.class)
class WorkOrderQueryServiceTest {

	private static final long ADMIN_EMPLOYEE_ID = 1L;
	private static final long MECHANIC_ID = 20L;
	private static final long OTHER_MECHANIC_ID = 21L;
	private static final long CUSTOMER_ID = 10L;
	private static final long OTHER_CUSTOMER_ID = 11L;
	private static final long VEHICLE_ID = 30L;
	private static final Pageable FIRST_PAGE = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "intakeDate"));

	@Mock
	private WorkOrderRepository workOrders;
	@Mock
	private CustomerRepository customers;
	@Mock
	private VehicleService vehicleService;
	@Mock
	private CurrentActor actor;

	private WorkOrderQueryService service;
	private WorkOrder order;

	@BeforeEach
	void createServiceAndAnOrder() {
		service = new WorkOrderQueryService(workOrders, customers, vehicleService, new WorkOrderMapper(), actor);
		Customer customer = withId(TestData.customer().build(), CUSTOMER_ID);
		Vehicle vehicle = withId(TestData.vehicle(customer).build(), VEHICLE_ID);
		Employee advisor = withId(TestData.employee().role(Role.ADMIN).fullName("Ada Admin").build(), ADMIN_EMPLOYEE_ID);
		Employee mechanic = withId(TestData.employee().fullName("Mario Mechanic").build(), MECHANIC_ID);
		order = withId(TestData.workOrder(customer, vehicle, advisor), 100L);
		order.setMechanic(mechanic);
	}

	// visibility is built from the caller

	@Test
	void restrictsAMechanicToTheOrdersAssignedToThemWhateverMechanicIdTheyAsk() {
		actingAs(Role.MECHANIC, MECHANIC_ID, null);
		returnsOnePage();

		service.list(new WorkOrderFilter(null, null, null, OTHER_MECHANIC_ID, null, null), FIRST_PAGE);

		// Own id from the token AND the requested id: a conjunction that nothing satisfies, never the requested id alone.
		assertThat(comparedValues(capturedSpecification())).containsExactlyInAnyOrder(MECHANIC_ID, OTHER_MECHANIC_ID);
	}

	@Test
	void restrictsACustomerToTheirOwnOrdersWhateverCustomerIdTheyAsk() {
		actingAs(Role.CUSTOMER, null, CUSTOMER_ID);
		returnsOnePage();

		service.list(new WorkOrderFilter(null, null, null, null, null, OTHER_CUSTOMER_ID), FIRST_PAGE);

		assertThat(comparedValues(capturedSpecification())).containsExactlyInAnyOrder(CUSTOMER_ID, OTHER_CUSTOMER_ID);
	}

	@Test
	void addsNoVisibilityPredicateForAnAdminAndPassesTheFiltersOn() {
		actingAs(Role.ADMIN, ADMIN_EMPLOYEE_ID, null);
		returnsOnePage();

		service.list(new WorkOrderFilter(WorkOrderStatus.READY, null, null, MECHANIC_ID, VEHICLE_ID, CUSTOMER_ID), FIRST_PAGE);

		assertThat(comparedValues(capturedSpecification())).containsExactlyInAnyOrder(WorkOrderStatus.READY, MECHANIC_ID,
				VEHICLE_ID, CUSTOMER_ID);
	}

	@Test
	void comparesAMechanicsOwnIdEvenWhenNoFilterIsGiven() {
		actingAs(Role.MECHANIC, MECHANIC_ID, null);
		returnsOnePage();

		service.list(WorkOrderFilter.none(), FIRST_PAGE);

		assertThat(comparedValues(capturedSpecification())).containsExactly(MECHANIC_ID);
	}

	@Test
	void comparesTheOrdersCustomerForACustomerAndNotTheVehicleOwner() {
		actingAs(Role.CUSTOMER, null, CUSTOMER_ID);
		returnsOnePage();

		service.list(WorkOrderFilter.none(), FIRST_PAGE);

		ArgumentCaptor<Specification<WorkOrder>> captor = specificationCaptor();
		verify(workOrders).findAll(captor.capture(), any(Pageable.class));
		Root<WorkOrder> root = mockRoot();
		captor.getValue().toPredicate(root, mock(CriteriaQuery.class), mock(CriteriaBuilder.class));
		verify(root).get("customer");
	}

	@Test
	void givesAMechanicWithoutAnEmployeeIdAndACustomerWithoutACustomerIdAnEmptyPageWithoutQuerying() {
		actingAs(Role.MECHANIC, null, null);
		assertThat(service.list(WorkOrderFilter.none(), FIRST_PAGE).content()).isEmpty();

		actingAs(Role.CUSTOMER, null, null);
		PageResponse<WorkOrderResponse> page = service.list(WorkOrderFilter.none(), FIRST_PAGE);

		assertThat(page.content()).isEmpty();
		assertThat(page.totalElements()).isZero();
		assertThat(page.page()).isZero();
		assertThat(page.size()).isEqualTo(20);
		verifyNoInteractions(workOrders);
	}

	// paging and mapping

	@Test
	void appendsTheIdAsTieBreakerInTheDirectionOfTheFirstSortOrder() {
		actingAs(Role.ADMIN, ADMIN_EMPLOYEE_ID, null);
		returnsOnePage();

		service.list(WorkOrderFilter.none(), PageRequest.of(2, 5, Sort.by(Sort.Direction.ASC, "total")));
		service.list(WorkOrderFilter.none(), FIRST_PAGE);

		ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
		verify(workOrders, atLeast(2)).findAll(any(Specification.class), captor.capture());
		Pageable ascending = captor.getAllValues().get(0);
		Pageable descending = captor.getAllValues().get(1);
		assertThat(ascending.getPageNumber()).isEqualTo(2);
		assertThat(ascending.getPageSize()).isEqualTo(5);
		assertThat(ascending.getSort()).containsExactly(Sort.Order.asc("total"), Sort.Order.asc("id"));
		assertThat(descending.getSort()).containsExactly(Sort.Order.desc("intakeDate"), Sort.Order.desc("id"));
	}

	@Test
	void keepsThePagingMetadataOfTheRepositoryPage() {
		actingAs(Role.ADMIN, ADMIN_EMPLOYEE_ID, null);
		when(workOrders.findAll(any(Specification.class), any(Pageable.class)))
				.thenReturn(new PageImpl<>(List.of(order), PageRequest.of(1, 1), 3));

		PageResponse<WorkOrderResponse> page = service.list(WorkOrderFilter.none(), PageRequest.of(1, 1));

		assertThat(page.content()).hasSize(1);
		assertThat(page.page()).isEqualTo(1);
		assertThat(page.size()).isEqualTo(1);
		assertThat(page.totalElements()).isEqualTo(3);
		assertThat(page.totalPages()).isEqualTo(3);
	}

	@Test
	void mapsEachRoleToItsOwnVariantSoACustomerPageHasNoDiagnosticNotes() {
		order.setDiagnosticNotes("Internal note");
		returnsOnePage();

		actingAs(Role.ADMIN, ADMIN_EMPLOYEE_ID, null);
		assertThat(service.list(WorkOrderFilter.none(), FIRST_PAGE).content()).singleElement()
				.isInstanceOf(StaffWorkOrderResponse.class);
		actingAs(Role.MECHANIC, MECHANIC_ID, null);
		assertThat(service.list(WorkOrderFilter.none(), FIRST_PAGE).content()).singleElement()
				.isInstanceOf(StaffWorkOrderResponse.class);
		actingAs(Role.CUSTOMER, null, CUSTOMER_ID);
		assertThat(service.list(WorkOrderFilter.none(), FIRST_PAGE).content()).singleElement()
				.isInstanceOf(CustomerWorkOrderResponse.class);
	}

	// customer history

	@Test
	void listsTheOrdersPlacedUnderAnyExistingCustomerForAnAdmin() {
		actingAs(Role.ADMIN, ADMIN_EMPLOYEE_ID, null);
		when(customers.existsById(OTHER_CUSTOMER_ID)).thenReturn(true);
		returnsOnePage();

		PageResponse<WorkOrderResponse> page = service.listForCustomer(OTHER_CUSTOMER_ID, FIRST_PAGE);

		assertThat(page.content()).hasSize(1);
		assertThat(comparedValues(capturedSpecification())).containsExactly(OTHER_CUSTOMER_ID);
	}

	@Test
	void reportsAnUnknownCustomerAsNotFoundForAnAdminWithoutQueryingOrders() {
		actingAs(Role.ADMIN, ADMIN_EMPLOYEE_ID, null);
		when(customers.existsById(OTHER_CUSTOMER_ID)).thenReturn(false);

		assertThatThrownBy(() -> service.listForCustomer(OTHER_CUSTOMER_ID, FIRST_PAGE))
				.isInstanceOf(ResourceNotFoundException.class);
		verifyNoInteractions(workOrders);
	}

	@Test
	void listsACustomersOwnHistoryAndDeniesEveryOtherIdWithoutLookingItUp() {
		actingAs(Role.CUSTOMER, null, CUSTOMER_ID);
		returnsOnePage();

		assertThat(service.listForCustomer(CUSTOMER_ID, FIRST_PAGE).content()).hasSize(1);
		assertThat(comparedValues(capturedSpecification())).containsExactly(CUSTOMER_ID);

		assertThatThrownBy(() -> service.listForCustomer(OTHER_CUSTOMER_ID, FIRST_PAGE))
				.isInstanceOf(AccessDeniedException.class).hasMessage("Access is denied");
		verifyNoInteractions(customers);
	}

	@Test
	void deniesTheCustomerHistoryToAMechanic() {
		actingAs(Role.MECHANIC, MECHANIC_ID, null);

		assertThatThrownBy(() -> service.listForCustomer(CUSTOMER_ID, FIRST_PAGE)).isInstanceOf(AccessDeniedException.class);
		verifyNoInteractions(workOrders, customers);
	}

	// vehicle history

	@Test
	void listsEveryOrderOfTheVehicleForAnAdminWhoeverItWasPlacedUnder() {
		actingAs(Role.ADMIN, ADMIN_EMPLOYEE_ID, null);
		returnsOnePage();

		service.listForVehicle(VEHICLE_ID, FIRST_PAGE);

		verify(vehicleService).requireReadable(VEHICLE_ID);
		assertThat(comparedValues(capturedSpecification())).containsExactly(VEHICLE_ID);
	}

	@Test
	void limitsACustomersVehicleHistoryToTheOrdersPlacedUnderThem() {
		actingAs(Role.CUSTOMER, null, CUSTOMER_ID);
		returnsOnePage();

		service.listForVehicle(VEHICLE_ID, FIRST_PAGE);

		verify(vehicleService).requireReadable(VEHICLE_ID);
		assertThat(comparedValues(capturedSpecification())).containsExactlyInAnyOrder(VEHICLE_ID, CUSTOMER_ID);
	}

	@Test
	void doesNotQueryOrdersWhenTheVehicleAccessRuleDenies() {
		actingAs(Role.CUSTOMER, null, CUSTOMER_ID);
		when(vehicleService.requireReadable(VEHICLE_ID)).thenThrow(new AccessDeniedException("Access is denied"));

		assertThatThrownBy(() -> service.listForVehicle(VEHICLE_ID, FIRST_PAGE)).isInstanceOf(AccessDeniedException.class);
		verifyNoInteractions(workOrders);
	}

	@Test
	void passesAnUnknownVehicleOfAnAdminOnAsNotFound() {
		actingAs(Role.ADMIN, ADMIN_EMPLOYEE_ID, null);
		when(vehicleService.requireReadable(VEHICLE_ID)).thenThrow(ResourceNotFoundException.of("Vehicle", VEHICLE_ID));

		assertThatThrownBy(() -> service.listForVehicle(VEHICLE_ID, FIRST_PAGE)).isInstanceOf(ResourceNotFoundException.class);
		verifyNoInteractions(workOrders);
	}

	// helpers

	private void actingAs(Role role, Long employeeId, Long customerId) {
		lenient().when(actor.role()).thenReturn(role);
		lenient().when(actor.employeeId()).thenReturn(employeeId);
		lenient().when(actor.customerId()).thenReturn(customerId);
	}

	private void returnsOnePage() {
		lenient().when(workOrders.findAll(any(Specification.class), any(Pageable.class)))
				.thenAnswer(call -> new PageImpl<>(List.of(order), call.getArgument(1), 1));
	}

	@SuppressWarnings("unchecked")
	private static ArgumentCaptor<Specification<WorkOrder>> specificationCaptor() {
		return ArgumentCaptor.forClass((Class<Specification<WorkOrder>>) (Class<?>) Specification.class);
	}

	private Specification<WorkOrder> capturedSpecification() {
		ArgumentCaptor<Specification<WorkOrder>> captor = specificationCaptor();
		verify(workOrders).findAll(captor.capture(), any(Pageable.class));
		return captor.getValue();
	}

	/** Every value the specification compares a column with, found by evaluating it against mocked Criteria objects. */
	private static List<Object> comparedValues(Specification<WorkOrder> specification) {
		CriteriaBuilder builder = mock(CriteriaBuilder.class);
		specification.toPredicate(mockRoot(), mock(CriteriaQuery.class), builder);
		ArgumentCaptor<Object> values = ArgumentCaptor.forClass(Object.class);
		verify(builder, atLeast(0)).equal(any(Expression.class), values.capture());
		return values.getAllValues();
	}

	@SuppressWarnings("unchecked")
	private static Root<WorkOrder> mockRoot() {
		return mock(Root.class, Answers.RETURNS_DEEP_STUBS);
	}

	private static <T> T withId(T entity, long id) {
		ReflectionTestUtils.setField(entity, "id", id);
		return entity;
	}

}
