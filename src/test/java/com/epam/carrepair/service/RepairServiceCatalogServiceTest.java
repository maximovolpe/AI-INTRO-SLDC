package com.epam.carrepair.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.RepairServiceRepository;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.RepairServiceCreateRequest;
import com.epam.carrepair.service.dto.RepairServiceResponse;
import com.epam.carrepair.service.dto.RepairServiceUpdateRequest;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RepairServiceCatalogServiceTest {

	@Mock
	private RepairServiceRepository services;
	@Mock
	private LineItemRepository lineItems;
	@Mock
	private CurrentActor actor;

	private RepairServiceCatalogService catalog;

	@BeforeEach
	void createService() {
		catalog = new RepairServiceCatalogService(services, lineItems, actor);
	}

	// create

	@Test
	void createsAServiceWithTheCodeUpperCasedAndTheNameStripped() {
		asAdmin();
		when(services.saveAndFlush(any(RepairService.class))).thenAnswer(call -> call.getArgument(0));

		RepairServiceResponse response = catalog.create(new RepairServiceCreateRequest("oil.change-1", "  Oil change ",
				new BigDecimal("0.5"), new BigDecimal("49.90")));

		ArgumentCaptor<RepairService> saved = ArgumentCaptor.forClass(RepairService.class);
		verify(services).saveAndFlush(saved.capture());
		assertThat(saved.getValue().getCode()).isEqualTo("OIL.CHANGE-1");
		assertThat(saved.getValue().getName()).isEqualTo("Oil change");
		assertThat(saved.getValue().isActive()).isTrue();
		assertThat(response.code()).isEqualTo("OIL.CHANGE-1");
		assertThat(response.name()).isEqualTo("Oil change");
		assertThat(response.active()).isTrue();
	}

	@ParameterizedTest
	@CsvSource({"10,10.00", "10.5,10.50", "0,0.00", "10.00,10.00", "1234567890.12,1234567890.12", "10.005,10.01",
			"10.004,10.00"})
	void normalisesThePriceToTwoDecimals(String sent, String expected) {
		asAdmin();
		when(services.saveAndFlush(any(RepairService.class))).thenAnswer(call -> call.getArgument(0));

		RepairServiceResponse response = catalog.create(new RepairServiceCreateRequest("SVC", "Job",
				new BigDecimal("1"), new BigDecimal(sent)));

		assertThat(response.price()).isEqualByComparingTo(expected);
		assertThat(response.price().scale()).isEqualTo(2);
		assertThat(response.standardHours().scale()).isEqualTo(2);
	}

	@Test
	void refusesADuplicateCodeWithAConflictAndSavesNothing() {
		asAdmin();
		when(services.findByCode("OIL-CHANGE")).thenReturn(Optional.of(withId(1L, TestData.repairService().build())));

		assertThatThrownBy(() -> catalog.create(new RepairServiceCreateRequest("oil-change", "Another",
				new BigDecimal("1"), new BigDecimal("10"))))
				.isInstanceOf(ConflictException.class)
				.hasMessage("A service with code OIL-CHANGE already exists.");

		verify(services, never()).saveAndFlush(any());
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "0.00", "-1", "-0.01"})
	void rejectsNonPositiveStandardHoursAndSavesNothing(String hours) {
		asAdmin();

		assertThatThrownBy(() -> catalog.create(new RepairServiceCreateRequest("SVC", "Job", new BigDecimal(hours),
				new BigDecimal("10"))))
				.isInstanceOf(IllegalArgumentException.class);

		verify(services, never()).saveAndFlush(any());
	}

	@Test
	void rejectsANegativePriceAndSavesNothing() {
		asAdmin();

		assertThatThrownBy(() -> catalog.create(new RepairServiceCreateRequest("SVC", "Job", new BigDecimal("1"),
				new BigDecimal("-0.01"))))
				.isInstanceOf(IllegalArgumentException.class);

		verify(services, never()).saveAndFlush(any());
	}

	// update

	@Test
	void replacesEveryFieldOnUpdateAndMayRetireTheEntry() {
		asAdmin();
		RepairService existing = withId(5L, TestData.repairService().code("OLD").build());
		when(services.findById(5L)).thenReturn(Optional.of(existing));

		RepairServiceResponse response = catalog.update(5L, new RepairServiceUpdateRequest("new-code", " New name ",
				new BigDecimal("2"), new BigDecimal("75"), false));

		assertThat(response.code()).isEqualTo("NEW-CODE");
		assertThat(response.name()).isEqualTo("New name");
		assertThat(response.standardHours()).isEqualByComparingTo("2.00");
		assertThat(response.price()).isEqualByComparingTo("75.00");
		assertThat(response.price().scale()).isEqualTo(2);
		assertThat(response.active()).isFalse();
		verify(services).flush();
	}

	@Test
	void doesNotTreatTheOwnCodeAsAClashOnUpdate() {
		asAdmin();
		RepairService existing = withId(5L, TestData.repairService().code("SAME").build());
		when(services.findById(5L)).thenReturn(Optional.of(existing));

		RepairServiceResponse response = catalog.update(5L, new RepairServiceUpdateRequest("same", "Job",
				new BigDecimal("1"), new BigDecimal("10"), true));

		assertThat(response.code()).isEqualTo("SAME");
		verify(services, never()).findByCode(any());
	}

	@Test
	void refusesToTakeTheCodeOfAnotherServiceOnUpdate() {
		asAdmin();
		RepairService existing = withId(5L, TestData.repairService().code("MINE").build());
		RepairService other = withId(6L, TestData.repairService().code("TAKEN").build());
		when(services.findById(5L)).thenReturn(Optional.of(existing));
		when(services.findByCode("TAKEN")).thenReturn(Optional.of(other));

		assertThatThrownBy(() -> catalog.update(5L, new RepairServiceUpdateRequest("taken", "Job",
				new BigDecimal("1"), new BigDecimal("10"), true)))
				.isInstanceOf(ConflictException.class)
				.hasMessage("A service with code TAKEN already exists.");

		assertThat(existing.getCode()).isEqualTo("MINE");
	}

	@Test
	void reportsAnUnknownServiceAsNotFoundOnUpdateGetAndDelete() {
		asAdmin();
		when(services.findById(9L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> catalog.update(9L, new RepairServiceUpdateRequest("A", "Job", new BigDecimal("1"),
				new BigDecimal("10"), true))).isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> catalog.get(9L)).isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> catalog.delete(9L)).isInstanceOf(ResourceNotFoundException.class);
	}

	// delete

	@Test
	void refusesToDeleteAServiceThatLinesReferenceAndSuggestsDeactivating() {
		asAdmin();
		RepairService used = withId(3L, TestData.repairService().build());
		when(services.findById(3L)).thenReturn(Optional.of(used));
		when(lineItems.existsByServiceId(3L)).thenReturn(true);

		assertThatThrownBy(() -> catalog.delete(3L))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("cannot be deleted")
				.hasMessageContaining("deactivate");

		verify(services, never()).delete(any());
	}

	@Test
	void deletesAServiceThatNoLineReferences() {
		asAdmin();
		RepairService unused = withId(3L, TestData.repairService().build());
		when(services.findById(3L)).thenReturn(Optional.of(unused));
		when(lineItems.existsByServiceId(3L)).thenReturn(false);

		catalog.delete(3L);

		verify(services).delete(unused);
		verify(services).flush();
	}

	@Test
	void turnsALineThatAppearedConcurrentlyIntoAConflict() {
		asAdmin();
		RepairService service = withId(3L, TestData.repairService().build());
		when(services.findById(3L)).thenReturn(Optional.of(service));
		doThrow(new DataIntegrityViolationException("fk_line_item_service")).when(services).flush();

		assertThatThrownBy(() -> catalog.delete(3L))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("cannot be deleted");
	}

	// reads

	@Test
	void listsEveryEntryWhenNoActiveFilterIsGivenAndAppendsTheIdAsTieBreaker() {
		asMechanic();
		RepairService inactive = withId(2L, TestData.repairService().code("B").active(false).build());
		when(services.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(inactive),
				PageRequest.of(1, 5), 6));

		PageResponse<RepairServiceResponse> page = catalog.list(null, PageRequest.of(1, 5, Sort.by("price")));

		ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
		verify(services).findAll(pageable.capture());
		assertThat(pageable.getValue().getPageNumber()).isEqualTo(1);
		assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
		assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by("price").and(Sort.by("id")));
		assertThat(page.content()).extracting(RepairServiceResponse::active).containsExactly(false);
		assertThat(page.totalElements()).isEqualTo(6);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void filtersByTheActiveFlagWhenItIsGiven(boolean active) {
		asAdmin();
		when(services.findByActive(any(Boolean.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

		catalog.list(active, PageRequest.of(0, 20, Sort.by("code")));

		verify(services).findByActive(active, PageRequest.of(0, 20, Sort.by("code").and(Sort.by("id"))));
		verify(services, never()).findAll(any(Pageable.class));
	}

	@Test
	void returnsAnInactiveServiceById() {
		asMechanic();
		when(services.findById(4L)).thenReturn(Optional.of(withId(4L, TestData.repairService().active(false).build())));

		RepairServiceResponse response = catalog.get(4L);

		assertThat(response.active()).isFalse();
		assertThat(response.price()).isEqualByComparingTo("49.90");
	}

	// roles

	@Test
	void letsAMechanicReadButNotWrite() {
		asMechanic();
		when(services.findById(4L)).thenReturn(Optional.of(withId(4L, TestData.repairService().build())));

		assertThat(catalog.get(4L).id()).isEqualTo(4L);
		assertThatThrownBy(() -> catalog.create(new RepairServiceCreateRequest("A", "Job", new BigDecimal("1"),
				new BigDecimal("1")))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> catalog.update(4L, new RepairServiceUpdateRequest("A", "Job", new BigDecimal("1"),
				new BigDecimal("1"), true))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> catalog.delete(4L)).isInstanceOf(AccessDeniedException.class);
		verify(services, never()).saveAndFlush(any());
		verify(services, never()).delete(any());
	}

	@Test
	void deniesACustomerEverything() {
		when(actor.role()).thenReturn(Role.CUSTOMER);

		assertThatThrownBy(() -> catalog.get(1L)).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> catalog.list(null, PageRequest.of(0, 20))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> catalog.create(new RepairServiceCreateRequest("A", "Job", new BigDecimal("1"),
				new BigDecimal("1")))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> catalog.delete(1L)).isInstanceOf(AccessDeniedException.class);
	}

	private void asAdmin() {
		when(actor.role()).thenReturn(Role.ADMIN);
	}

	private void asMechanic() {
		when(actor.role()).thenReturn(Role.MECHANIC);
	}

	private static RepairService withId(Long id, RepairService service) {
		ReflectionTestUtils.setField(service, "id", id);
		return service;
	}

}
