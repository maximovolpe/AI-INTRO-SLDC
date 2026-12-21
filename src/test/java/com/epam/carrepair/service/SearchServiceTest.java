package com.epam.carrepair.service;

import java.util.List;
import java.util.Set;

import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.service.dto.SearchResponse;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SearchServiceTest {

	private static final Pageable FIRST_PAGE = PageRequest.of(0, 20);

	@Mock
	private CustomerRepository customers;

	@Mock
	private VehicleRepository vehicles;

	@InjectMocks
	private SearchService service;

	@BeforeEach
	void emptyResultsByDefault() {
		lenient().when(customers.searchLiveByPhone(anyString(), anyString(), any()))
				.thenReturn(Page.empty(FIRST_PAGE));
		lenient().when(customers.searchLiveByName(anyString(), any()))
				.thenReturn(Page.empty(FIRST_PAGE));
		lenient().when(vehicles.searchLive(anyString(), anyString(), any()))
				.thenReturn(Page.empty(FIRST_PAGE));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", " ", "a", "  a  ", "\t7\n" })
	void rejectsATextShorterThanTwoCharactersAfterTrimmingAndQueriesNothing(String query) {
		assertThatThrownBy(() -> service.search(query, FIRST_PAGE))
				.isInstanceOfSatisfying(InvalidRequestException.class,
						ex -> assertThat(ex.getField()).isEqualTo("q"));

		verifyNoInteractions(customers, vehicles);
	}

	@Test
	void acceptsExactlyTwoCharactersAfterTrimming() {
		service.search("  ab  ", FIRST_PAGE);

		verify(customers).searchLiveByName(eq("%ab%"), any());
		verify(vehicles).searchLive(eq("AB%"), eq("AB%"), any());
	}

	@Test
	void acceptsOneHundredCharactersAndRejectsOneHundredAndOne() {
		service.search("x".repeat(SearchService.MAX_QUERY_LENGTH), FIRST_PAGE);

		assertThatThrownBy(() -> service.search("x".repeat(SearchService.MAX_QUERY_LENGTH + 1), FIRST_PAGE))
				.isInstanceOfSatisfying(InvalidRequestException.class,
						ex -> assertThat(ex.getField()).isEqualTo("q"));
	}

	@Test
	void searchesNamesCaseInsensitivelyAsContainsWhenTheTextHasNoDigit() {
		service.search(" SmiTH ", FIRST_PAGE);

		verify(customers).searchLiveByName(eq("%smith%"), any());
		verify(customers, never()).searchLiveByPhone(anyString(), anyString(), any());
	}

	@Test
	void searchesVehiclesByUpperCasedVinAndPlatePrefixes() {
		service.search(" jtdkn3 ", FIRST_PAGE);

		verify(vehicles).searchLive(eq("JTDKN3%"), eq("JTDKN3%"), any());
	}

	@Test
	void searchesPhonesByTheNormalisedPrefixAndItsPlusFormWhenTheTextHasADigitAndNoPlus() {
		service.search("(600) 11-22", FIRST_PAGE);

		verify(customers).searchLiveByPhone(eq("6001122%"), eq("+6001122%"), any());
		verify(customers, never()).searchLiveByName(anyString(), any());
	}

	@Test
	void searchesPhonesWithASinglePrefixWhenTheTextStartsWithPlus() {
		service.search("+34 600-11", FIRST_PAGE);

		verify(customers).searchLiveByPhone(eq("+3460011%"), eq("+3460011%"), any());
	}

	@Test
	void matchesLikeWildcardsAndTheEscapeCharacterLiterally() {
		service.search("a%b_c!d", FIRST_PAGE);

		verify(customers).searchLiveByName(eq("%a!%b!_c!!d%"), any());
		verify(vehicles).searchLive(eq("A!%B!_C!!D%"), eq("A!%B!_C!!D%"), any());
	}

	@Test
	void escapesNothingInOrdinaryText() {
		assertThat(SearchService.escape("Jean-Luc O'Neil 42")).isEqualTo("Jean-Luc O'Neil 42");
		assertThat(SearchService.escape("%_!")).isEqualTo("!%!_!!");
	}

	@Test
	void usesThePageAndSizeForBothListsAndDropsAnySort() {
		service.search("ab", PageRequest.of(2, 5, Sort.by("fullName")));

		verify(customers).searchLiveByName(anyString(), eq(PageRequest.of(2, 5)));
		verify(vehicles).searchLive(anyString(), anyString(), eq(PageRequest.of(2, 5)));
	}

	@Test
	void mapsCustomersAndVehiclesWithTheOwnerNameAndKeepsThePagingMetadata() {
		Customer owner = withId(TestData.customer().fullName("Bea Owner").phone("+34611000000").email("bea@example.com")
				.build(), 7L);
		Vehicle vehicle = withId(TestData.vehicle(owner).vin("WVWZZZ1JZXW000001").licensePlate("AB 123 CD").build(), 9L);
		when(customers.searchLiveByPhone(anyString(), anyString(), any()))
				.thenReturn(new PageImpl<>(List.of(owner), PageRequest.of(1, 1), 3));
		when(vehicles.searchLive(anyString(), anyString(), any()))
				.thenReturn(new PageImpl<>(List.of(vehicle), PageRequest.of(1, 1), 2));
		when(customers.findAllById(Set.of(7L))).thenReturn(List.of(owner));

		SearchResponse response = service.search("+34611", PageRequest.of(1, 1));

		assertThat(response.customers().content()).singleElement().satisfies(customer -> {
			assertThat(customer.id()).isEqualTo(7L);
			assertThat(customer.fullName()).isEqualTo("Bea Owner");
			assertThat(customer.phone()).isEqualTo("+34611000000");
			assertThat(customer.email()).isEqualTo("bea@example.com");
		});
		assertThat(response.customers().page()).isEqualTo(1);
		assertThat(response.customers().size()).isEqualTo(1);
		assertThat(response.customers().totalElements()).isEqualTo(3);
		assertThat(response.customers().totalPages()).isEqualTo(3);
		assertThat(response.vehicles().content()).singleElement().satisfies(found -> {
			assertThat(found.id()).isEqualTo(9L);
			assertThat(found.customerId()).isEqualTo(7L);
			assertThat(found.ownerName()).isEqualTo("Bea Owner");
			assertThat(found.vin()).isEqualTo("WVWZZZ1JZXW000001");
			assertThat(found.licensePlate()).isEqualTo("AB 123 CD");
			assertThat(found.make()).isEqualTo("Toyota");
			assertThat(found.model()).isEqualTo("Corolla");
			assertThat(found.modelYear()).isEqualTo(2018);
		});
		assertThat(response.vehicles().totalElements()).isEqualTo(2);
		assertThat(response.vehicles().totalPages()).isEqualTo(2);
	}

	@Test
	void loadsNoOwnersWhenNoVehicleMatches() {
		service.search("zz", FIRST_PAGE);

		verify(customers, never()).findAllById(any());
	}

	private static <T> T withId(T entity, Long id) {
		ReflectionTestUtils.setField(entity, "id", id);
		return entity;
	}

}
