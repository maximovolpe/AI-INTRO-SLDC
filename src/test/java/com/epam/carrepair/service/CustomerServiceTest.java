package com.epam.carrepair.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.service.dto.CustomerAccountRequest;
import com.epam.carrepair.service.dto.CustomerAccountResponse;
import com.epam.carrepair.service.dto.CustomerRequest;
import com.epam.carrepair.service.dto.CustomerResponse;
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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final Instant NOW = Instant.parse("2026-12-17T09:30:00Z");

	@Mock
	private CustomerRepository customers;
	@Mock
	private VehicleRepository vehicles;
	@Mock
	private UserAccountRepository accounts;

	private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

	private CustomerService service;

	@BeforeEach
	void createService() {
		service = new CustomerService(customers, vehicles, accounts, passwordEncoder,
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	// create

	@Test
	void normalisesThePhoneAndTheEmailAndStripsTheNameOnCreate() {
		when(customers.save(any(Customer.class))).thenAnswer(call -> call.getArgument(0));

		CustomerResponse response = service.create(
				new CustomerRequest("  Alice Example ", "+34 (600) 111-222", "  Alice@Example.COM "));

		ArgumentCaptor<Customer> saved = ArgumentCaptor.forClass(Customer.class);
		verify(customers).save(saved.capture());
		assertThat(saved.getValue().getFullName()).isEqualTo("Alice Example");
		assertThat(saved.getValue().getPhone()).isEqualTo("+34600111222");
		assertThat(saved.getValue().getEmail()).isEqualTo("alice@example.com");
		assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
		assertThat(saved.getValue().isDeleted()).isFalse();
		assertThat(response.phone()).isEqualTo("+34600111222");
		assertThat(response.account()).isNull();
	}

	@Test
	void storesABlankEmailAsNone() {
		when(customers.save(any(Customer.class))).thenAnswer(call -> call.getArgument(0));

		CustomerResponse response = service.create(new CustomerRequest("Alice Example", "600111222", "   "));

		assertThat(response.email()).isNull();
	}

	// read

	@Test
	void listsOnlyLiveCustomersWithAStableSortAndTheirLogins() {
		Customer alice = customer(1L, false);
		Customer bob = customer(2L, false);
		UserAccount aliceLogin = account(10L, "alice", 1L, true);
		when(customers.findAllByDeletedFalse(any(Pageable.class)))
				.thenReturn(new PageImpl<>(List.of(alice, bob), PageRequest.of(0, 2), 5));
		when(accounts.findByCustomerIdIn(List.of(1L, 2L))).thenReturn(List.of(aliceLogin));

		PageResponse<CustomerResponse> page = service.list(PageRequest.of(0, 2, Sort.by("fullName")));

		ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
		verify(customers).findAllByDeletedFalse(pageable.capture());
		assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by("fullName").and(Sort.by("id")));
		assertThat(page.totalElements()).isEqualTo(5);
		assertThat(page.content()).hasSize(2);
		assertThat(page.content().get(0).account().username()).isEqualTo("alice");
		assertThat(page.content().get(1).account()).isNull();
	}

	@Test
	void doesNotLookUpLoginsForAnEmptyPage() {
		when(customers.findAllByDeletedFalse(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

		PageResponse<CustomerResponse> page = service.list(PageRequest.of(0, 20));

		assertThat(page.content()).isEmpty();
		verifyNoInteractions(accounts);
	}

	@Test
	void returnsADeletedCustomerOnGetWithTheDeletedFlag() {
		Customer deleted = customer(7L, true);
		when(customers.findById(7L)).thenReturn(Optional.of(deleted));
		when(accounts.findByCustomerId(7L)).thenReturn(Optional.of(account(70L, "gone", 7L, false)));

		CustomerResponse response = service.get(7L);

		assertThat(response.deleted()).isTrue();
		assertThat(response.deletedAt()).isEqualTo(NOW);
		assertThat(response.account().enabled()).isFalse();
	}

	@Test
	void reportsAnUnknownCustomerAsNotFound() {
		when(customers.findById(99L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.get(99L)).isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.update(99L, new CustomerRequest("A B", "600111222", null)))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.delete(99L)).isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.requireActive(99L)).isInstanceOf(ResourceNotFoundException.class);
	}

	// update

	@Test
	void replacesEveryFieldOnUpdateAndNormalisesThePhone() {
		Customer customer = customer(1L, false);
		when(customers.findById(1L)).thenReturn(Optional.of(customer));
		when(accounts.findByCustomerId(1L)).thenReturn(Optional.empty());

		CustomerResponse response = service.update(1L, new CustomerRequest(" Alice B. ", "+34 600-333-444", null));

		assertThat(customer.getFullName()).isEqualTo("Alice B.");
		assertThat(customer.getPhone()).isEqualTo("+34600333444");
		assertThat(customer.getEmail()).isNull();
		assertThat(response.fullName()).isEqualTo("Alice B.");
	}

	@Test
	void rejectsAnUpdateOfADeletedCustomerAndChangesNothing() {
		Customer deleted = customer(1L, true);
		when(customers.findById(1L)).thenReturn(Optional.of(deleted));

		assertThatThrownBy(() -> service.update(1L, new CustomerRequest("Changed Name", "600999888", null)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("deleted");

		assertThat(deleted.getFullName()).isEqualTo("Alice Example");
		assertThat(deleted.getPhone()).isEqualTo("+34600111222");
	}

	// delete

	@Test
	void softDeletesTheCustomerDelegatesToTheVehiclesAndDisablesTheLogin() {
		Customer customer = customer(1L, false);
		UserAccount login = account(10L, "alice", 1L, true);
		when(customers.findById(1L)).thenReturn(Optional.of(customer));
		when(vehicles.softDeleteByCustomerId(anyLong(), any(Instant.class))).thenReturn(2);
		when(accounts.findByCustomerId(1L)).thenReturn(Optional.of(login));

		service.delete(1L);

		assertThat(customer.isDeleted()).isTrue();
		assertThat(customer.getDeletedAt()).isEqualTo(NOW);
		assertThat(login.isEnabled()).isFalse();
		// The bulk update clears the persistence context, so the login must be loaded after it.
		InOrder order = inOrder(vehicles, accounts);
		order.verify(vehicles).softDeleteByCustomerId(1L, NOW);
		order.verify(accounts).findByCustomerId(1L);
	}

	@Test
	void softDeletesACustomerThatHasNoLogin() {
		Customer customer = customer(1L, false);
		when(customers.findById(1L)).thenReturn(Optional.of(customer));
		when(vehicles.softDeleteByCustomerId(1L, NOW)).thenReturn(0);
		when(accounts.findByCustomerId(1L)).thenReturn(Optional.empty());

		service.delete(1L);

		assertThat(customer.isDeleted()).isTrue();
	}

	@Test
	void deletingTwiceIsIdempotentAndKeepsTheFirstDeletionTime() {
		Instant earlier = Instant.parse("2026-12-01T00:00:00Z");
		Customer deleted = customer(1L, false);
		deleted.markDeleted(earlier);
		when(customers.findById(1L)).thenReturn(Optional.of(deleted));

		service.delete(1L);

		assertThat(deleted.getDeletedAt()).isEqualTo(earlier);
		verify(vehicles, never()).softDeleteByCustomerId(anyLong(), any());
		verifyNoInteractions(accounts);
	}

	// logins

	@Test
	void createsACustomerLoginWithABcryptHashAndTheCustomerRole() {
		when(customers.findById(1L)).thenReturn(Optional.of(customer(1L, false)));
		when(accounts.saveAndFlush(any(UserAccount.class))).thenAnswer(call -> call.getArgument(0));

		CustomerAccountResponse response = service.createAccount(1L, new CustomerAccountRequest("alice", PASSWORD));

		ArgumentCaptor<UserAccount> saved = ArgumentCaptor.forClass(UserAccount.class);
		verify(accounts).saveAndFlush(saved.capture());
		assertThat(saved.getValue().getRole()).isEqualTo(Role.CUSTOMER);
		assertThat(saved.getValue().getCustomerId()).isEqualTo(1L);
		assertThat(saved.getValue().getEmployee()).isNull();
		assertThat(saved.getValue().isEnabled()).isTrue();
		String hash = saved.getValue().getPasswordHash();
		assertThat(hash).isNotEqualTo(PASSWORD).matches("\\$2[aby]\\$\\d{2}\\$.{53}");
		assertThat(passwordEncoder.matches(PASSWORD, hash)).isTrue();
		assertThat(response.username()).isEqualTo("alice");
		assertThat(response.enabled()).isTrue();
		assertThat(response.toString()).doesNotContain(PASSWORD).doesNotContain(hash);
	}

	@Test
	void refusesASecondLoginForTheSameCustomer() {
		when(customers.findById(1L)).thenReturn(Optional.of(customer(1L, false)));
		when(accounts.existsByCustomerId(1L)).thenReturn(true);

		assertThatThrownBy(() -> service.createAccount(1L, new CustomerAccountRequest("alice2", PASSWORD)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("already has a login");

		verify(accounts, never()).saveAndFlush(any());
	}

	@Test
	void refusesAUsernameThatIsTaken() {
		when(customers.findById(1L)).thenReturn(Optional.of(customer(1L, false)));
		when(accounts.existsByUsername("alice")).thenReturn(true);

		assertThatThrownBy(() -> service.createAccount(1L, new CustomerAccountRequest("alice", PASSWORD)))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("username");

		verify(accounts, never()).saveAndFlush(any());
	}

	@Test
	void refusesALoginForADeletedCustomer() {
		when(customers.findById(1L)).thenReturn(Optional.of(customer(1L, true)));

		assertThatThrownBy(() -> service.createAccount(1L, new CustomerAccountRequest("alice", PASSWORD)))
				.isInstanceOf(ConflictException.class);

		verify(accounts, never()).saveAndFlush(any());
	}

	@Test
	void disablesAndEnablesTheLoginOfALiveCustomer() {
		UserAccount login = account(10L, "alice", 1L, true);
		when(customers.findById(1L)).thenReturn(Optional.of(customer(1L, false)));
		when(accounts.findByCustomerId(1L)).thenReturn(Optional.of(login));

		assertThat(service.setAccountEnabled(1L, false).enabled()).isFalse();
		assertThat(login.isEnabled()).isFalse();
		assertThat(service.setAccountEnabled(1L, true).enabled()).isTrue();
		assertThat(login.isEnabled()).isTrue();
	}

	@Test
	void refusesToEnableTheLoginOfADeletedCustomerButStillAllowsDisablingIt() {
		UserAccount login = account(10L, "alice", 1L, false);
		when(customers.findById(1L)).thenReturn(Optional.of(customer(1L, true)));
		when(accounts.findByCustomerId(1L)).thenReturn(Optional.of(login));

		assertThatThrownBy(() -> service.setAccountEnabled(1L, true)).isInstanceOf(ConflictException.class);
		assertThat(login.isEnabled()).isFalse();
		assertThat(service.setAccountEnabled(1L, false).enabled()).isFalse();
	}

	@Test
	void reportsACustomerWithoutALoginAsNotFoundWhenTheLoginIsToggled() {
		when(customers.findById(1L)).thenReturn(Optional.of(customer(1L, false)));
		when(accounts.findByCustomerId(1L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.setAccountEnabled(1L, true)).isInstanceOf(ResourceNotFoundException.class);
	}

	// requireActive

	@Test
	void returnsTheLiveCustomerEntityFromRequireActive() {
		Customer customer = customer(1L, false);
		when(customers.findById(1L)).thenReturn(Optional.of(customer));

		assertThat(service.requireActive(1L)).isSameAs(customer);
	}

	@Test
	void refusesADeletedCustomerFromRequireActiveWithAConflict() {
		when(customers.findById(1L)).thenReturn(Optional.of(customer(1L, true)));

		assertThatThrownBy(() -> service.requireActive(1L)).isInstanceOf(ConflictException.class);
	}

	@Test
	void returnsTheLockedLiveCustomerFromRequireActiveForUpdate() {
		Customer customer = customer(1L, false);
		when(customers.findByIdForUpdate(1L)).thenReturn(Optional.of(customer));

		assertThat(service.requireActiveForUpdate(1L)).isSameAs(customer);
	}

	@Test
	void refusesAnUnknownOrDeletedCustomerFromRequireActiveForUpdate() {
		when(customers.findByIdForUpdate(99L)).thenReturn(Optional.empty());
		when(customers.findByIdForUpdate(1L)).thenReturn(Optional.of(customer(1L, true)));

		assertThatThrownBy(() -> service.requireActiveForUpdate(99L)).isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.requireActiveForUpdate(1L)).isInstanceOf(ConflictException.class);
	}

	// helpers

	private static Customer customer(Long id, boolean deleted) {
		Customer customer = TestData.customer().build();
		ReflectionTestUtils.setField(customer, "id", id);
		if (deleted) {
			customer.markDeleted(NOW);
		}
		return customer;
	}

	private static UserAccount account(Long id, String username, Long customerId, boolean enabled) {
		UserAccount account = UserAccount.forCustomer(username, "$2a$10$notarealhashvalue", customerId);
		account.setEnabled(enabled);
		ReflectionTestUtils.setField(account, "id", id);
		return account;
	}

}
