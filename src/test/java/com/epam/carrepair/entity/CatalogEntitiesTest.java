package com.epam.carrepair.entity;

import java.math.BigDecimal;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogEntitiesTest {

	@Test
	void scalesServicePriceAndHoursToTwoDecimalsHalfUp() {
		RepairService service = new RepairService("S-1", "Service", new BigDecimal("0.505"), new BigDecimal("19.995"));

		assertThat(service.getStandardHours()).isEqualTo(new BigDecimal("0.51"));
		assertThat(service.getPrice()).isEqualTo(new BigDecimal("20.00"));
		assertThat(service.isActive()).isTrue();
	}

	@Test
	void rejectsNegativeServicePrice() {
		assertThatThrownBy(() -> TestData.repairService().price("-0.01").build())
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsServiceHoursThatAreZeroOrRoundToZero() {
		assertThatThrownBy(() -> TestData.repairService().standardHours("0").build())
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> TestData.repairService().standardHours("0.004").build())
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> TestData.repairService().standardHours("-1").build())
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsNegativePartPricesAndKeepsTheOldValueWhenASetterFails() {
		Part part = TestData.part().build();

		assertThatThrownBy(() -> part.setSalePrice(new BigDecimal("-1"))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> part.setPurchasePrice(new BigDecimal("-1")))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(part.getSalePrice()).isEqualByComparingTo("12.99");
		assertThat(part.getPurchasePrice()).isEqualByComparingTo("6.40");
	}

	@Test
	void rejectsMissingRequiredCatalogueValues() {
		assertThatThrownBy(() -> new RepairService(null, "n", BigDecimal.ONE, BigDecimal.ONE))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new Part("sku", null, BigDecimal.ONE, BigDecimal.ONE))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new Part("sku", "n", null, BigDecimal.ONE)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsACustomerRoleForAnEmployee() {
		assertThatThrownBy(() -> new Employee("Eve", Role.CUSTOMER, BigDecimal.TEN))
				.isInstanceOf(IllegalArgumentException.class);
		Employee employee = TestData.employee().build();
		assertThatThrownBy(() -> employee.setRole(Role.CUSTOMER)).isInstanceOf(IllegalArgumentException.class);
		assertThat(employee.getRole()).isEqualTo(Role.MECHANIC);
	}

	@Test
	void scalesTheHourlyRateAndRejectsNegativeRates() {
		Employee employee = new Employee("Eve", Role.ADMIN, new BigDecimal("30"));

		assertThat(employee.getHourlyRate()).isEqualTo(new BigDecimal("30.00"));
		assertThatThrownBy(() -> employee.setHourlyRate(new BigDecimal("-1")))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void takesTheAccountRoleFromTheEmployee() {
		UserAccount admin = TestData.accountFor(TestData.employee().role(Role.ADMIN).build(), "ana");
		UserAccount mechanic = TestData.accountFor(TestData.employee().role(Role.MECHANIC).build(), "mario");

		assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
		assertThat(mechanic.getRole()).isEqualTo(Role.MECHANIC);
		assertThat(admin.getCustomerId()).isNull();
		assertThat(admin.isEnabled()).isTrue();
	}

	@Test
	void linksACustomerAccountToTheCustomerIdOnly() {
		UserAccount account = TestData.accountForCustomer(7L, "alice");

		assertThat(account.getRole()).isEqualTo(Role.CUSTOMER);
		assertThat(account.getCustomerId()).isEqualTo(7L);
		assertThat(account.getEmployee()).isNull();
	}

	@Test
	void neverPrintsThePasswordHash() {
		UserAccount account = UserAccount.forCustomer("alice", "secret-hash-value", 7L);

		assertThat(account.toString()).contains("alice").doesNotContain("secret-hash-value")
				.doesNotContainIgnoringCase("passwordHash");
	}

	@Test
	void rejectsMissingAccountValues() {
		assertThatThrownBy(() -> UserAccount.forCustomer(null, "h", 1L)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> UserAccount.forCustomer("u", null, 1L)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> UserAccount.forCustomer("u", "h", null)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> UserAccount.forEmployee("u", "h", null)).isInstanceOf(NullPointerException.class);
	}

}
