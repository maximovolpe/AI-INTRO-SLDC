package com.epam.carrepair.repository;

import java.math.BigDecimal;
import java.util.List;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Part;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.support.TestData;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs against the test profile database (H2 in PostgreSQL mode, schema from the real Flyway migration) with
 * {@code ddl-auto=validate}, so a context that starts proves the mappings agree with the migration. Every test is
 * rolled back by the {@code @DataJpaTest} transaction.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CatalogAccountRepositoryIT {

	private static final Sort BY_ID = Sort.by("id");

	@Autowired
	private RepairServiceRepository services;

	@Autowired
	private PartRepository parts;

	@Autowired
	private EmployeeRepository employees;

	@Autowired
	private UserAccountRepository accounts;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private TestEntityManager entityManager;

	@Value("${spring.jpa.hibernate.ddl-auto}")
	private String ddlAuto;

	@Test
	void validatesTheMappingsAgainstTheMigration() {
		assertThat(ddlAuto).isEqualTo("validate");
	}

	@Test
	void savesAndLoadsARepairService() {
		RepairService saved = services.save(TestData.repairService().code("BRAKE-PADS").name("Brake pad replacement")
				.standardHours("1.5").price("120.5").active(false).build());
		flushAndClear();

		RepairService loaded = services.findById(saved.getId()).orElseThrow();

		assertThat(loaded.getCode()).isEqualTo("BRAKE-PADS");
		assertThat(loaded.getName()).isEqualTo("Brake pad replacement");
		assertThat(loaded.getStandardHours()).isEqualByComparingTo("1.50");
		assertThat(loaded.getPrice()).isEqualByComparingTo("120.50");
		assertThat(loaded.getPrice().scale()).isEqualTo(2);
		assertThat(loaded.isActive()).isFalse();
	}

	@Test
	void findsARepairServiceByCode() {
		services.save(TestData.repairService().code("OIL-CHANGE").build());
		services.save(TestData.repairService().code("TYRES").name("Tyre swap").build());
		flushAndClear();

		assertThat(services.findByCode("TYRES")).get().extracting(RepairService::getName).isEqualTo("Tyre swap");
		assertThat(services.findByCode("MISSING")).isEmpty();
		assertThat(services.existsByCode("OIL-CHANGE")).isTrue();
		assertThat(services.existsByCode("MISSING")).isFalse();
	}

	@Test
	void rejectsARepairServiceWithAnExistingCode() {
		services.save(TestData.repairService().code("DUPLICATE").build());
		RepairService duplicate = TestData.repairService().code("DUPLICATE").name("Another").build();

		assertThatThrownBy(() -> services.saveAndFlush(duplicate)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void pagesRepairServices() {
		services.save(TestData.repairService().code("S-1").build());
		services.save(TestData.repairService().code("S-2").build());
		services.save(TestData.repairService().code("S-3").build());
		flushAndClear();

		Page<RepairService> page = services.findAll(PageRequest.of(1, 2, BY_ID));

		assertThat(page.getTotalElements()).isEqualTo(3);
		assertThat(page.getContent()).extracting(RepairService::getCode).containsExactly("S-3");
	}

	@Test
	void savesAndLoadsAPart() {
		Part saved = parts.save(TestData.part().sku("BRK-0042").name("Brake disc").purchasePrice("40")
				.salePrice("79.99").active(false).build());
		flushAndClear();

		Part loaded = parts.findById(saved.getId()).orElseThrow();

		assertThat(loaded.getSku()).isEqualTo("BRK-0042");
		assertThat(loaded.getName()).isEqualTo("Brake disc");
		assertThat(loaded.getPurchasePrice()).isEqualByComparingTo("40.00");
		assertThat(loaded.getSalePrice()).isEqualByComparingTo("79.99");
		assertThat(loaded.getSalePrice().scale()).isEqualTo(2);
		assertThat(loaded.isActive()).isFalse();
	}

	@Test
	void findsAPartBySku() {
		parts.save(TestData.part().sku("FLT-0001").build());
		parts.save(TestData.part().sku("FLT-0002").name("Air filter").build());
		flushAndClear();

		assertThat(parts.findBySku("FLT-0002")).get().extracting(Part::getName).isEqualTo("Air filter");
		assertThat(parts.findBySku("MISSING")).isEmpty();
		assertThat(parts.existsBySku("FLT-0001")).isTrue();
		assertThat(parts.existsBySku("MISSING")).isFalse();
	}

	@Test
	void rejectsAPartWithAnExistingSku() {
		parts.save(TestData.part().sku("DUPLICATE").build());
		Part duplicate = TestData.part().sku("DUPLICATE").name("Another").build();

		assertThatThrownBy(() -> parts.saveAndFlush(duplicate)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void pagesParts() {
		parts.save(TestData.part().sku("P-1").build());
		parts.save(TestData.part().sku("P-2").build());
		flushAndClear();

		Page<Part> page = parts.findAll(PageRequest.of(0, 1, BY_ID));

		assertThat(page.getTotalElements()).isEqualTo(2);
		assertThat(page.getContent()).extracting(Part::getSku).containsExactly("P-1");
	}

	@Test
	void savesAndLoadsAnEmployee() {
		Employee saved = employees.save(TestData.employee().fullName("Ana Admin").role(Role.ADMIN)
				.hourlyRate("45").specialization(null).build());
		flushAndClear();

		Employee loaded = employees.findById(saved.getId()).orElseThrow();

		assertThat(loaded.getFullName()).isEqualTo("Ana Admin");
		assertThat(loaded.getRole()).isEqualTo(Role.ADMIN);
		assertThat(loaded.getHourlyRate()).isEqualByComparingTo("45.00");
		assertThat(loaded.getSpecialization()).isNull();
		assertThat(loaded.isActive()).isTrue();
	}

	@Test
	void pagesEmployees() {
		employees.save(TestData.employee().fullName("First").build());
		employees.save(TestData.employee().fullName("Second").build());
		flushAndClear();

		Page<Employee> page = employees.findAll(PageRequest.of(0, 10, BY_ID));

		assertThat(page.getContent()).extracting(Employee::getFullName).containsExactly("First", "Second");
	}

	@Test
	void savesAndLoadsAnEmployeeAccountTogetherWithItsEmployee() {
		Employee employee = employees.save(TestData.employee().build());
		accounts.save(TestData.accountFor(employee, "mario"));
		flushAndClear();

		UserAccount byUsername = accounts.findByUsername("mario").orElseThrow();
		UserAccount byEmployee = accounts.findByEmployeeId(employee.getId()).orElseThrow();

		assertThat(Hibernate.isInitialized(byUsername.getEmployee())).isTrue();
		assertThat(byUsername.getEmployee().getId()).isEqualTo(employee.getId());
		assertThat(byUsername.getEmployee().getFullName()).isEqualTo("Mario Mechanic");
		assertThat(byUsername.getRole()).isEqualTo(Role.MECHANIC);
		assertThat(byUsername.getCustomerId()).isNull();
		assertThat(byUsername.isEnabled()).isTrue();
		assertThat(byUsername.getPasswordHash()).isEqualTo(TestData.PASSWORD_HASH);
		assertThat(Hibernate.isInitialized(byEmployee.getEmployee())).isTrue();
		assertThat(byEmployee.getId()).isEqualTo(byUsername.getId());
	}

	@Test
	void savesAndLoadsAnAdminAccountWithTheAdminRole() {
		Employee admin = employees.save(TestData.employee().role(Role.ADMIN).fullName("Ana Admin").build());
		accounts.save(TestData.accountFor(admin, "ana"));
		flushAndClear();

		UserAccount loaded = accounts.findByUsername("ana").orElseThrow();

		assertThat(loaded.getRole()).isEqualTo(Role.ADMIN);
		assertThat(loaded.getEmployee().getRole()).isEqualTo(Role.ADMIN);
	}

	@Test
	void savesAndLoadsACustomerAccountWithItsCustomerId() {
		Customer customer = customers.save(TestData.customer().build());
		accounts.save(TestData.accountForCustomer(customer.getId(), "alice"));
		flushAndClear();

		UserAccount byCustomer = accounts.findByCustomerId(customer.getId()).orElseThrow();

		assertThat(byCustomer.getUsername()).isEqualTo("alice");
		assertThat(byCustomer.getRole()).isEqualTo(Role.CUSTOMER);
		assertThat(byCustomer.getCustomerId()).isEqualTo(customer.getId());
		assertThat(byCustomer.getEmployee()).isNull();
		assertThat(accounts.findByUsername("alice")).get().extracting(UserAccount::getCustomerId)
				.isEqualTo(customer.getId());
	}

	@Test
	void persistsTheEnabledFlagAndNewPasswordHash() {
		Employee employee = employees.save(TestData.employee().build());
		UserAccount account = accounts.save(TestData.accountFor(employee, "mario"));
		account.setEnabled(false);
		account.setPasswordHash("{bcrypt}replacement");
		flushAndClear();

		UserAccount loaded = accounts.findByUsername("mario").orElseThrow();

		assertThat(loaded.isEnabled()).isFalse();
		assertThat(loaded.getPasswordHash()).isEqualTo("{bcrypt}replacement");
	}

	@Test
	void reportsWhichLoginsExist() {
		Employee employee = employees.save(TestData.employee().build());
		Customer customer = customers.save(TestData.customer().build());
		accounts.save(TestData.accountFor(employee, "mario"));
		accounts.save(TestData.accountForCustomer(customer.getId(), "alice"));
		Employee unlinkedEmployee = employees.save(TestData.employee().fullName("No Login").build());
		Customer unlinkedCustomer = customers.save(TestData.customer().phone("+34600999888").build());
		flushAndClear();

		assertThat(accounts.existsByUsername("mario")).isTrue();
		assertThat(accounts.existsByUsername("nobody")).isFalse();
		assertThat(accounts.existsByEmployeeId(employee.getId())).isTrue();
		assertThat(accounts.existsByEmployeeId(unlinkedEmployee.getId())).isFalse();
		assertThat(accounts.existsByCustomerId(customer.getId())).isTrue();
		assertThat(accounts.existsByCustomerId(unlinkedCustomer.getId())).isFalse();
		assertThat(accounts.findByUsername("nobody")).isEmpty();
		assertThat(accounts.findByEmployeeId(unlinkedEmployee.getId())).isEmpty();
		assertThat(accounts.findByCustomerId(unlinkedCustomer.getId())).isEmpty();
	}

	@Test
	void rejectsAnAccountWithAnExistingUsername() {
		Employee first = employees.save(TestData.employee().build());
		Employee second = employees.save(TestData.employee().fullName("Second").build());
		accounts.save(TestData.accountFor(first, "duplicate"));
		UserAccount duplicate = TestData.accountFor(second, "duplicate");

		assertThatThrownBy(() -> accounts.saveAndFlush(duplicate)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsASecondAccountForTheSameEmployee() {
		Employee employee = employees.save(TestData.employee().build());
		accounts.save(TestData.accountFor(employee, "first"));
		UserAccount second = TestData.accountFor(employee, "second");

		assertThatThrownBy(() -> accounts.saveAndFlush(second)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsASecondAccountForTheSameCustomer() {
		Customer customer = customers.save(TestData.customer().build());
		accounts.save(TestData.accountForCustomer(customer.getId(), "first"));
		UserAccount second = TestData.accountForCustomer(customer.getId(), "second");

		assertThatThrownBy(() -> accounts.saveAndFlush(second)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsACustomerAccountForAnUnknownCustomer() {
		UserAccount orphan = TestData.accountForCustomer(987_654L, "orphan");

		assertThatThrownBy(() -> accounts.saveAndFlush(orphan)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void keepsMoneyAtScaleTwoAcrossTheCatalogue() {
		RepairService service = services.save(TestData.repairService().price("0.005").build());
		Part part = parts.save(TestData.part().purchasePrice("1.114").salePrice("1.115").build());
		flushAndClear();

		assertThat(services.findById(service.getId()).orElseThrow().getPrice()).isEqualTo(new BigDecimal("0.01"));
		Part loaded = parts.findById(part.getId()).orElseThrow();
		assertThat(loaded.getPurchasePrice()).isEqualTo(new BigDecimal("1.11"));
		assertThat(loaded.getSalePrice()).isEqualTo(new BigDecimal("1.12"));
		assertThat(List.of(loaded.getPurchasePrice(), loaded.getSalePrice())).allSatisfy(price -> assertThat(price.scale())
				.isEqualTo(2));
	}

	private void flushAndClear() {
		entityManager.flush();
		entityManager.clear();
	}

}
