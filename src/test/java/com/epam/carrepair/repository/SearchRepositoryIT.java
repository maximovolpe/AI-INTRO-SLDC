package com.epam.carrepair.repository;

import java.util.List;

import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.service.SearchService;
import com.epam.carrepair.service.dto.SearchCustomerResult;
import com.epam.carrepair.service.dto.SearchResponse;
import com.epam.carrepair.service.dto.SearchVehicleResult;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The search queries of {@link CustomerRepository} and {@link VehicleRepository} on the test database, driven through
 * {@link SearchService} so the matching rules of Assumption 18 (normalisation, the {@code +} form, escaping) are
 * exercised together with the SQL. Every row is created inside the rolled-back test transaction; names, phones and
 * VINs use the prefixes {@code Quillon}, {@code +49151777}, {@code SRCHVIN} that no other test uses.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(SearchService.class)
class SearchRepositoryIT {

	@Autowired
	private SearchService search;

	@Autowired
	private CustomerRepository customers;

	@Autowired
	private VehicleRepository vehicles;

	@Autowired
	private TestEntityManager entityManager;

	private Customer quentin;
	private Customer rosa;
	private Vehicle quentinsCar;
	private Vehicle rosasCar;

	@BeforeEach
	void seed() {
		quentin = customers.save(TestData.customer().fullName("Quentin Quillonworth").phone("+49 151 7770 0001")
				.email("quentin@example.com").build());
		rosa = customers.save(TestData.customer().fullName("Rosa quillON").phone("0151-777 00 002").email(null).build());
		Customer deleted = customers.save(TestData.customer().fullName("Quillon Deleted").phone("+4915177700003")
				.build());
		quentinsCar = vehicles.save(TestData.vehicle(quentin).vin("srchvin0000000001").licensePlate("sr 77 ab").build());
		rosasCar = vehicles.save(TestData.vehicle(rosa).vin("SRCHVIN0000000002").licensePlate("SR-78").build());
		Vehicle deletedCar = vehicles.save(TestData.vehicle(deleted).vin("SRCHVIN0000000003").licensePlate("SR 77 ZZ")
				.build());
		deleted.markDeleted(TestData.NOW);
		deletedCar.markDeleted(TestData.NOW);
		entityManager.flush();
		entityManager.clear();
	}

	// vehicles

	@ParameterizedTest
	@ValueSource(strings = { "SRCHVIN0000000001", "srchvin0000000001", " SrChViN0000000001 " })
	void findsAVehicleByItsExactVinInAnyCase(String query) {
		assertThat(vehicleIds(run(query))).containsExactly(quentinsCar.getId());
	}

	@ParameterizedTest
	@ValueSource(strings = { "SRCHVIN", "srchvin", "SrchVin00000000" })
	void findsLiveVehiclesByAVinPrefixInAnyCaseOrderedByVin(String query) {
		assertThat(vehicleIds(run(query))).containsExactly(quentinsCar.getId(), rosasCar.getId());
	}

	@ParameterizedTest
	@ValueSource(strings = { "SR 77 AB", "sr 77 ab", "  sr 77  ", "Sr 7" })
	void findsAVehicleByItsPlateDespiteSurroundingSpacesAndCase(String query) {
		assertThat(vehicleIds(run(query))).containsExactly(quentinsCar.getId());
	}

	@Test
	void matchesAPlateFromItsStartOnly() {
		assertThat(vehicleIds(run("sr-7"))).containsExactly(rosasCar.getId());
		assertThat(vehicleIds(run("77 AB"))).isEmpty();
	}

	@Test
	void returnsTheOwnerOfEachVehicle() {
		SearchVehicleResult found = run("srchvin0000000001").vehicles().content().getFirst();

		assertThat(found.customerId()).isEqualTo(quentin.getId());
		assertThat(found.ownerName()).isEqualTo("Quentin Quillonworth");
		assertThat(found.vin()).isEqualTo("SRCHVIN0000000001");
		assertThat(found.licensePlate()).isEqualTo("SR 77 AB");
	}

	// customers by phone

	@ParameterizedTest
	@ValueSource(strings = { "+4915177700001", "+49 151 7770 0001", "+49 (151) 777-00", " +49-151 " })
	void findsACustomerByAPhonePrefixDespiteFormatting(String query) {
		assertThat(customerIds(run(query))).containsExactly(quentin.getId());
	}

	@ParameterizedTest
	@ValueSource(strings = { "4915177700001", "49 151 777", "(49) 151" })
	void findsANumberStoredWithPlusWhenTheTextHasNoPlus(String query) {
		assertThat(customerIds(run(query))).containsExactly(quentin.getId());
	}

	@Test
	void findsANumberStoredWithoutPlusFromItsStart() {
		assertThat(customerIds(run("0151 777"))).containsExactly(rosa.getId());
	}

	@Test
	void doesNotFindANumberStoredWithACountryCodeByItsNationalPart() {
		assertThat(customerIds(run("151 7770 0001"))).isEmpty();
	}

	@Test
	void searchesOnlyPhonesWhenTheTextHasADigit() {
		assertThat(customerIds(run("Quillon 1"))).isEmpty();
	}

	// customers by name

	@ParameterizedTest
	@ValueSource(strings = { "quillon", "QUILLON", "uillo", " QuIlLoN " })
	void findsLiveCustomersByANameFragmentInAnyCaseOrderedByName(String query) {
		SearchResponse response = run(query);

		assertThat(customerIds(response)).containsExactly(quentin.getId(), rosa.getId());
		assertThat(response.customers().content()).extracting(SearchCustomerResult::email)
				.containsExactly("quentin@example.com", null);
	}

	@Test
	void treatsLikeWildcardsInTheTextLiterally() {
		assertThat(customerIds(run("Qu%on"))).isEmpty();
		assertThat(customerIds(run("Quillon_orth"))).isEmpty();
		assertThat(vehicleIds(run("SRCH_IN"))).isEmpty();
		assertThat(vehicleIds(run("%RCHVIN"))).isEmpty();
	}

	// nothing found, soft-delete, paging

	@ParameterizedTest
	@ValueSource(strings = { "zzzz-nothing", "+49999", "NOVIN123" })
	void returnsEmptyPagesWhenNothingMatches(String query) {
		SearchResponse response = run(query);

		assertThat(response.customers().content()).isEmpty();
		assertThat(response.customers().totalElements()).isZero();
		assertThat(response.vehicles().content()).isEmpty();
		assertThat(response.vehicles().totalElements()).isZero();
	}

	@Test
	void neverReturnsSoftDeletedCustomersOrVehicles() {
		assertThat(customerIds(run("Quillon Deleted"))).isEmpty();
		assertThat(customerIds(run("+4915177700003"))).isEmpty();
		assertThat(vehicleIds(run("SRCHVIN0000000003"))).isEmpty();
		assertThat(vehicleIds(run("SR 77 ZZ"))).isEmpty();
	}

	@Test
	void pagesBothListsWithTheSamePageAndSize() {
		SearchResponse first = search.search("SRCHVIN", PageRequest.of(0, 1));
		SearchResponse second = search.search("SRCHVIN", PageRequest.of(1, 1));

		assertThat(vehicleIds(first)).containsExactly(quentinsCar.getId());
		assertThat(vehicleIds(second)).containsExactly(rosasCar.getId());
		assertThat(second.vehicles().page()).isEqualTo(1);
		assertThat(second.vehicles().size()).isEqualTo(1);
		assertThat(second.vehicles().totalElements()).isEqualTo(2);
		assertThat(second.vehicles().totalPages()).isEqualTo(2);

		SearchResponse names = search.search("quillon", PageRequest.of(1, 1));
		assertThat(customerIds(names)).containsExactly(rosa.getId());
		assertThat(names.customers().totalElements()).isEqualTo(2);
		assertThat(names.customers().totalPages()).isEqualTo(2);
	}

	private SearchResponse run(String query) {
		return search.search(query, PageRequest.of(0, 20));
	}

	private static List<Long> customerIds(SearchResponse response) {
		return response.customers().content().stream().map(SearchCustomerResult::id).toList();
	}

	private static List<Long> vehicleIds(SearchResponse response) {
		return response.vehicles().content().stream().map(SearchVehicleResult::id).toList();
	}

}
