package com.epam.carrepair.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.WorkOrderPhotoRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.dto.EmployeeAccountRequest;
import com.epam.carrepair.service.dto.EmployeeAccountResponse;
import com.epam.carrepair.service.dto.EmployeeCreateRequest;
import com.epam.carrepair.service.dto.EmployeeResponse;
import com.epam.carrepair.service.dto.EmployeeUpdateRequest;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmployeeServiceTest {

	private static final String PASSWORD = "Correct-Horse-9";

	@Mock
	private EmployeeRepository employees;
	@Mock
	private UserAccountRepository accounts;
	@Mock
	private WorkOrderRepository workOrders;
	@Mock
	private LineItemRepository lineItems;
	@Mock
	private PaymentRepository payments;
	@Mock
	private WorkOrderPhotoRepository photos;

	private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

	private EmployeeService service;

	@BeforeEach
	void createService() {
		service = new EmployeeService(employees, accounts, workOrders, lineItems, payments, photos, passwordEncoder);
	}

	// create

	@Test
	void createsAnEmployeeWithoutALogin() {
		EmployeeResponse response = service.create(new EmployeeCreateRequest("  Mario Mechanic ", Role.MECHANIC,
				new BigDecimal("32.5"), "  ", null));

		ArgumentCaptor<Employee> saved = ArgumentCaptor.forClass(Employee.class);
		verify(employees).save(saved.capture());
		assertThat(saved.getValue().getFullName()).isEqualTo("Mario Mechanic");
		assertThat(saved.getValue().getSpecialization()).isNull();
		assertThat(saved.getValue().isActive()).isTrue();
		assertThat(response.account()).isNull();
		assertThat(response.hourlyRate()).isEqualByComparingTo("32.50");
		assertThat(response.hourlyRate().scale()).isEqualTo(2);
		verify(accounts, never()).saveAndFlush(any());
	}

	@Test
	void createsAnEmployeeTogetherWithAStaffLoginWhoseRoleMatches() {
		when(accounts.saveAndFlush(any(UserAccount.class))).thenAnswer(call -> call.getArgument(0));

		EmployeeResponse response = service.create(new EmployeeCreateRequest("Ada Admin", Role.ADMIN,
				BigDecimal.ZERO, "Office", new EmployeeAccountRequest("ada", PASSWORD)));

		assertThat(response.account()).isNotNull();
		assertThat(response.account().username()).isEqualTo("ada");
		assertThat(response.account().role()).isEqualTo(Role.ADMIN);
		assertThat(response.account().enabled()).isTrue();
	}

	@Test
	void storesThePasswordAsABcryptHashAndNeverInThePlain() {
		when(accounts.saveAndFlush(any(UserAccount.class))).thenAnswer(call -> call.getArgument(0));

		EmployeeResponse response = service.create(new EmployeeCreateRequest("Mario Mechanic", Role.MECHANIC,
				BigDecimal.TEN, null, new EmployeeAccountRequest("mario", PASSWORD)));

		ArgumentCaptor<UserAccount> saved = ArgumentCaptor.forClass(UserAccount.class);
		verify(accounts).saveAndFlush(saved.capture());
		String hash = saved.getValue().getPasswordHash();
		assertThat(hash).isNotEqualTo(PASSWORD).matches("\\$2[aby]\\$\\d{2}\\$.{53}");
		assertThat(passwordEncoder.matches(PASSWORD, hash)).isTrue();
		assertThat(response.toString()).doesNotContain(PASSWORD).doesNotContain(hash);
	}

	@Test
	void rejectsADuplicateUsernameWithAConflictAndSavesNothing() {
		when(accounts.existsByUsername("ada")).thenReturn(true);

		assertThatThrownBy(() -> service.create(new EmployeeCreateRequest("Ada Admin", Role.ADMIN, BigDecimal.ZERO,
				null, new EmployeeAccountRequest("ada", PASSWORD))))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("username");

		verify(employees, never()).save(any());
		verify(accounts, never()).saveAndFlush(any());
	}

	// list and get

	@Test
	@SuppressWarnings("unchecked")
	void listsAPageWithTheLoginOfEachEmployeeAndAStableSort() {
		Employee first = employee(1L, Role.ADMIN, true);
		Employee second = employee(2L, Role.MECHANIC, true);
		UserAccount login = account(10L, "ada", first, true);
		Pageable requested = PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "fullName"));
		when(employees.findAll(any(Specification.class), any(Pageable.class)))
				.thenReturn(new PageImpl<>(List.of(first, second), requested, 5));
		when(accounts.findByEmployeeIdIn(List.of(1L, 2L))).thenReturn(List.of(login));

		PageResponse<EmployeeResponse> page = service.list(Role.ADMIN, true, requested);

		ArgumentCaptor<Pageable> used = ArgumentCaptor.forClass(Pageable.class);
		verify(employees).findAll(any(Specification.class), used.capture());
		assertThat(used.getValue().getPageNumber()).isEqualTo(1);
		assertThat(used.getValue().getPageSize()).isEqualTo(2);
		assertThat(used.getValue().getSort().stream().map(Sort.Order::getProperty)).containsExactly("fullName", "id");
		assertThat(page.totalElements()).isEqualTo(5);
		assertThat(page.content()).hasSize(2);
		assertThat(page.content().get(0).account().username()).isEqualTo("ada");
		assertThat(page.content().get(1).account()).isNull();
	}

	@Test
	void getsAnEmployeeWithItsLogin() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(accounts.findByEmployeeId(3L)).thenReturn(Optional.of(account(11L, "mario", mechanic, false)));

		EmployeeResponse response = service.get(3L);

		assertThat(response.id()).isEqualTo(3L);
		assertThat(response.account().enabled()).isFalse();
	}

	@Test
	void reportsAnUnknownEmployeeAsNotFound() {
		when(employees.findById(99L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.get(99L)).isInstanceOf(ResourceNotFoundException.class);
	}

	// update

	@Test
	void deactivatingAnEmployeeDisablesItsLogin() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		UserAccount login = account(11L, "mario", mechanic, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(accounts.findByEmployeeId(3L)).thenReturn(Optional.of(login));

		EmployeeResponse response = service.update(3L, updateRequest(Role.MECHANIC, false));

		assertThat(mechanic.isActive()).isFalse();
		assertThat(login.isEnabled()).isFalse();
		assertThat(response.active()).isFalse();
		assertThat(response.account().enabled()).isFalse();
	}

	@Test
	void keepsTheLoginEnabledWhileTheEmployeeStaysActive() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		UserAccount login = account(11L, "mario", mechanic, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(accounts.findByEmployeeId(3L)).thenReturn(Optional.of(login));

		service.update(3L, new EmployeeUpdateRequest(" Mario M. ", Role.MECHANIC, new BigDecimal("40"), "Brakes", true));

		assertThat(mechanic.getFullName()).isEqualTo("Mario M.");
		assertThat(mechanic.getHourlyRate()).isEqualByComparingTo("40.00");
		assertThat(mechanic.getSpecialization()).isEqualTo("Brakes");
		assertThat(login.isEnabled()).isTrue();
	}

	@Test
	void reactivatingAnEmployeeLeavesTheLoginDisabledUntilItIsEnabledExplicitly() {
		Employee mechanic = employee(3L, Role.MECHANIC, false);
		UserAccount login = account(11L, "mario", mechanic, false);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(accounts.findByEmployeeId(3L)).thenReturn(Optional.of(login));

		service.update(3L, updateRequest(Role.MECHANIC, true));

		assertThat(mechanic.isActive()).isTrue();
		assertThat(login.isEnabled()).isFalse();
	}

	@Test
	void changingTheRoleOfAnEmployeeKeepsItsLoginInStep() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		UserAccount login = account(11L, "mario", mechanic, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(accounts.findByEmployeeId(3L)).thenReturn(Optional.of(login));

		service.update(3L, updateRequest(Role.ADMIN, true));

		assertThat(mechanic.getRole()).isEqualTo(Role.ADMIN);
		assertThat(login.getRole()).isEqualTo(Role.ADMIN);
	}

	@Test
	void locksTheEnabledAdministratorsBeforeLoadingAnythingToChange() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(accounts.findByEmployeeId(3L)).thenReturn(Optional.empty());

		service.update(3L, updateRequest(Role.MECHANIC, true));

		InOrder order = inOrder(accounts, employees);
		order.verify(accounts).findEnabledByRoleForUpdate(Role.ADMIN);
		order.verify(employees).findById(3L);
	}

	@Test
	void refusesToDeactivateTheLastEnabledAdministrator() {
		Employee admin = employee(1L, Role.ADMIN, true);
		UserAccount login = account(10L, "ada", admin, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of(login));
		when(employees.findById(1L)).thenReturn(Optional.of(admin));
		when(accounts.findByEmployeeId(1L)).thenReturn(Optional.of(login));

		assertThatThrownBy(() -> service.update(1L, updateRequest(Role.ADMIN, false)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("last enabled administrator");

		assertThat(admin.isActive()).isTrue();
		assertThat(login.isEnabled()).isTrue();
	}

	@Test
	void refusesToDemoteTheLastEnabledAdministrator() {
		Employee admin = employee(1L, Role.ADMIN, true);
		UserAccount login = account(10L, "ada", admin, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of(login));
		when(employees.findById(1L)).thenReturn(Optional.of(admin));
		when(accounts.findByEmployeeId(1L)).thenReturn(Optional.of(login));

		assertThatThrownBy(() -> service.update(1L, updateRequest(Role.MECHANIC, true)))
				.isInstanceOf(ConflictException.class);

		assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
		assertThat(login.getRole()).isEqualTo(Role.ADMIN);
	}

	@Test
	void deactivatesAnAdministratorWhenAnotherEnabledOneRemains() {
		Employee admin = employee(1L, Role.ADMIN, true);
		Employee other = employee(2L, Role.ADMIN, true);
		UserAccount login = account(10L, "ada", admin, true);
		UserAccount otherLogin = account(12L, "bob", other, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of(login, otherLogin));
		when(employees.findById(1L)).thenReturn(Optional.of(admin));
		when(accounts.findByEmployeeId(1L)).thenReturn(Optional.of(login));

		service.update(1L, updateRequest(Role.ADMIN, false));

		assertThat(admin.isActive()).isFalse();
		assertThat(login.isEnabled()).isFalse();
	}

	@Test
	void letsTheOnlyAdministratorWithoutALoginBeDeactivated() {
		Employee admin = employee(1L, Role.ADMIN, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(1L)).thenReturn(Optional.of(admin));
		when(accounts.findByEmployeeId(1L)).thenReturn(Optional.empty());

		service.update(1L, updateRequest(Role.ADMIN, false));

		assertThat(admin.isActive()).isFalse();
	}

	// delete

	@Test
	void deletesAnUnreferencedEmployeeTogetherWithItsLoginLoginFirst() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		UserAccount login = account(11L, "mario", mechanic, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(accounts.findByEmployeeId(3L)).thenReturn(Optional.of(login));

		service.delete(3L);

		InOrder order = inOrder(accounts, employees);
		order.verify(accounts).delete(login);
		order.verify(employees).delete(mechanic);
		order.verify(employees).flush();
	}

	@Test
	void refusesToDeleteAnEmployeeThatAnOrderReferencesAsAdvisorOrMechanic() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(workOrders.existsByAdvisorIdOrMechanicId(3L, 3L)).thenReturn(true);

		assertThatThrownBy(() -> service.delete(3L)).isInstanceOf(ConflictException.class)
				.hasMessageContaining("referenced");

		verify(employees, never()).delete(any(Employee.class));
		verify(accounts, never()).delete(any());
	}

	@Test
	void refusesToDeleteAnEmployeeThatPerformedALine() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(lineItems.existsByPerformedById(3L)).thenReturn(true);

		assertThatThrownBy(() -> service.delete(3L)).isInstanceOf(ConflictException.class);

		verify(employees, never()).delete(any(Employee.class));
	}

	@Test
	void refusesToDeleteAnEmployeeWhoseLoginRecordedAPayment() {
		Employee admin = employee(1L, Role.ADMIN, true);
		UserAccount login = account(10L, "ada", admin, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of(login, account(12L, "bob",
				employee(2L, Role.ADMIN, true), true)));
		when(employees.findById(1L)).thenReturn(Optional.of(admin));
		when(accounts.findByEmployeeId(1L)).thenReturn(Optional.of(login));
		when(payments.existsByRecordedById(10L)).thenReturn(true);

		assertThatThrownBy(() -> service.delete(1L)).isInstanceOf(ConflictException.class)
				.hasMessageContaining("recorded payments");

		verify(accounts, never()).delete(any());
		verify(employees, never()).delete(any(Employee.class));
	}

	@Test
	void refusesToDeleteAnEmployeeWhoseLoginUploadedAPhoto() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		UserAccount login = account(11L, "mario", mechanic, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(accounts.findByEmployeeId(3L)).thenReturn(Optional.of(login));
		when(photos.existsByUploadedById(11L)).thenReturn(true);

		assertThatThrownBy(() -> service.delete(3L)).isInstanceOf(ConflictException.class);

		verify(employees, never()).delete(any(Employee.class));
	}

	@Test
	void refusesToDeleteTheLastEnabledAdministrator() {
		Employee admin = employee(1L, Role.ADMIN, true);
		UserAccount login = account(10L, "ada", admin, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of(login));
		when(employees.findById(1L)).thenReturn(Optional.of(admin));
		when(accounts.findByEmployeeId(1L)).thenReturn(Optional.of(login));

		assertThatThrownBy(() -> service.delete(1L)).isInstanceOf(ConflictException.class)
				.hasMessageContaining("last enabled administrator");

		verify(employees, never()).delete(any(Employee.class));
	}

	@Test
	void reportsDeletingAnUnknownEmployeeAsNotFound() {
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(99L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.delete(99L)).isInstanceOf(ResourceNotFoundException.class);
	}

	// logins

	@Test
	void createsALoginForAnEmployeeThatHasNone() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(accounts.saveAndFlush(any(UserAccount.class))).thenAnswer(call -> call.getArgument(0));

		EmployeeAccountResponse response = service.createAccount(3L, new EmployeeAccountRequest("mario", PASSWORD));

		assertThat(response.username()).isEqualTo("mario");
		assertThat(response.role()).isEqualTo(Role.MECHANIC);
		assertThat(response.enabled()).isTrue();
	}

	@Test
	void refusesASecondLoginForTheSameEmployee() {
		when(employees.findById(3L)).thenReturn(Optional.of(employee(3L, Role.MECHANIC, true)));
		when(accounts.existsByEmployeeId(3L)).thenReturn(true);

		assertThatThrownBy(() -> service.createAccount(3L, new EmployeeAccountRequest("mario", PASSWORD)))
				.isInstanceOf(ConflictException.class).hasMessageContaining("already has a login");

		verify(accounts, never()).saveAndFlush(any());
	}

	@Test
	void refusesALoginForAnInactiveEmployee() {
		when(employees.findById(3L)).thenReturn(Optional.of(employee(3L, Role.MECHANIC, false)));

		assertThatThrownBy(() -> service.createAccount(3L, new EmployeeAccountRequest("mario", PASSWORD)))
				.isInstanceOf(ConflictException.class).hasMessageContaining("inactive");
	}

	@Test
	void refusesALoginWithATakenUsername() {
		when(employees.findById(3L)).thenReturn(Optional.of(employee(3L, Role.MECHANIC, true)));
		when(accounts.existsByUsername("mario")).thenReturn(true);

		assertThatThrownBy(() -> service.createAccount(3L, new EmployeeAccountRequest("mario", PASSWORD)))
				.isInstanceOf(ConflictException.class).hasMessageContaining("username");
	}

	@Test
	void disablesAndReEnablesALogin() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		UserAccount login = account(11L, "mario", mechanic, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(accounts.findByEmployeeId(3L)).thenReturn(Optional.of(login));

		assertThat(service.setAccountEnabled(3L, false).enabled()).isFalse();
		assertThat(login.isEnabled()).isFalse();
		assertThat(service.setAccountEnabled(3L, true).enabled()).isTrue();
		assertThat(login.isEnabled()).isTrue();
	}

	@Test
	void refusesToEnableTheLoginOfAnInactiveEmployee() {
		Employee mechanic = employee(3L, Role.MECHANIC, false);
		UserAccount login = account(11L, "mario", mechanic, false);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));
		when(accounts.findByEmployeeId(3L)).thenReturn(Optional.of(login));

		assertThatThrownBy(() -> service.setAccountEnabled(3L, true)).isInstanceOf(ConflictException.class)
				.hasMessageContaining("inactive");

		assertThat(login.isEnabled()).isFalse();
	}

	@Test
	void refusesToDisableTheLastEnabledAdministratorLogin() {
		Employee admin = employee(1L, Role.ADMIN, true);
		UserAccount login = account(10L, "ada", admin, true);
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of(login));
		when(employees.findById(1L)).thenReturn(Optional.of(admin));
		when(accounts.findByEmployeeId(1L)).thenReturn(Optional.of(login));

		assertThatThrownBy(() -> service.setAccountEnabled(1L, false)).isInstanceOf(ConflictException.class)
				.hasMessageContaining("last enabled administrator");

		assertThat(login.isEnabled()).isTrue();
	}

	@Test
	void reportsALoginRequestForAnEmployeeWithoutOneAsNotFound() {
		when(accounts.findEnabledByRoleForUpdate(Role.ADMIN)).thenReturn(List.of());
		when(employees.findById(3L)).thenReturn(Optional.of(employee(3L, Role.MECHANIC, true)));
		when(accounts.findByEmployeeId(3L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.setAccountEnabled(3L, false)).isInstanceOf(ResourceNotFoundException.class);
	}

	// requireActiveMechanic

	@Test
	void returnsAnActiveMechanic() {
		Employee mechanic = employee(3L, Role.MECHANIC, true);
		when(employees.findById(3L)).thenReturn(Optional.of(mechanic));

		assertThat(service.requireActiveMechanic(3L)).isSameAs(mechanic);
	}

	@Test
	void refusesAnAdministratorAsMechanic() {
		when(employees.findById(1L)).thenReturn(Optional.of(employee(1L, Role.ADMIN, true)));

		assertThatThrownBy(() -> service.requireActiveMechanic(1L)).isInstanceOf(ConflictException.class);
	}

	@Test
	void refusesAnInactiveMechanic() {
		when(employees.findById(3L)).thenReturn(Optional.of(employee(3L, Role.MECHANIC, false)));

		assertThatThrownBy(() -> service.requireActiveMechanic(3L)).isInstanceOf(ConflictException.class);
	}

	@Test
	void reportsAnUnknownMechanicAsNotFound() {
		when(employees.findById(99L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.requireActiveMechanic(99L)).isInstanceOf(ResourceNotFoundException.class);
	}

	private static EmployeeUpdateRequest updateRequest(Role role, boolean active) {
		return new EmployeeUpdateRequest("Some Name", role, new BigDecimal("20.00"), null, active);
	}

	private static Employee employee(Long id, Role role, boolean active) {
		Employee employee = TestData.employee().role(role).active(active).build();
		ReflectionTestUtils.setField(employee, "id", id);
		return employee;
	}

	private static UserAccount account(Long id, String username, Employee employee, boolean enabled) {
		UserAccount account = UserAccount.forEmployee(username, "$2a$10$notarealhashvalue", employee);
		account.setEnabled(enabled);
		ReflectionTestUtils.setField(account, "id", id);
		return account;
	}

}
