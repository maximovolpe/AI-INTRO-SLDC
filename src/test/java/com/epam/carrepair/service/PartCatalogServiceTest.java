package com.epam.carrepair.service;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Part;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PartRepository;
import com.epam.carrepair.service.dto.AdminPartResponse;
import com.epam.carrepair.service.dto.MechanicPartResponse;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.PartCreateRequest;
import com.epam.carrepair.service.dto.PartResponse;
import com.epam.carrepair.service.dto.PartUpdateRequest;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
class PartCatalogServiceTest {

	@Mock
	private PartRepository parts;
	@Mock
	private LineItemRepository lineItems;
	@Mock
	private CurrentActor actor;

	private PartCatalogService catalog;

	@BeforeEach
	void createService() {
		catalog = new PartCatalogService(parts, lineItems, actor);
	}

	// create

	@Test
	void createsAPartWithTheSkuUpperCasedAndBothPricesAtTwoDecimals() {
		asAdmin();
		when(parts.saveAndFlush(any(Part.class))).thenAnswer(call -> call.getArgument(0));

		AdminPartResponse response = catalog.create(new PartCreateRequest("flt-0001", "  Oil filter ",
				new BigDecimal("6.4"), new BigDecimal("13")));

		ArgumentCaptor<Part> saved = ArgumentCaptor.forClass(Part.class);
		verify(parts).saveAndFlush(saved.capture());
		assertThat(saved.getValue().getSku()).isEqualTo("FLT-0001");
		assertThat(saved.getValue().getName()).isEqualTo("Oil filter");
		assertThat(saved.getValue().isActive()).isTrue();
		assertThat(response.sku()).isEqualTo("FLT-0001");
		assertThat(response.purchasePrice()).isEqualByComparingTo("6.40");
		assertThat(response.purchasePrice().scale()).isEqualTo(2);
		assertThat(response.salePrice()).isEqualByComparingTo("13.00");
		assertThat(response.salePrice().scale()).isEqualTo(2);
	}

	@ParameterizedTest
	@CsvSource({"0,0.00", "0.01,0.01", "19.99,19.99", "1234567890.12,1234567890.12", "10.005,10.01", "10.004,10.00"})
	void normalisesBothPricesToTwoDecimals(String sent, String expected) {
		asAdmin();
		when(parts.saveAndFlush(any(Part.class))).thenAnswer(call -> call.getArgument(0));

		AdminPartResponse response = catalog.create(new PartCreateRequest("P", "Part", new BigDecimal(sent),
				new BigDecimal(sent)));

		assertThat(response.purchasePrice()).isEqualByComparingTo(expected);
		assertThat(response.salePrice()).isEqualByComparingTo(expected);
		assertThat(response.purchasePrice().scale()).isEqualTo(2);
		assertThat(response.salePrice().scale()).isEqualTo(2);
	}

	@Test
	void refusesADuplicateSkuWithAConflictAndSavesNothing() {
		asAdmin();
		when(parts.findBySku("FLT-0001")).thenReturn(Optional.of(withId(1L, TestData.part().build())));

		assertThatThrownBy(() -> catalog.create(new PartCreateRequest("flt-0001", "Another", new BigDecimal("1"),
				new BigDecimal("2"))))
				.isInstanceOf(ConflictException.class)
				.hasMessage("A part with SKU FLT-0001 already exists.");

		verify(parts, never()).saveAndFlush(any());
	}

	@Test
	void rejectsANegativePriceAndSavesNothing() {
		asAdmin();

		assertThatThrownBy(() -> catalog.create(new PartCreateRequest("P", "Part", new BigDecimal("1"),
				new BigDecimal("-0.01"))))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> catalog.create(new PartCreateRequest("P", "Part", new BigDecimal("-1"),
				new BigDecimal("1"))))
				.isInstanceOf(IllegalArgumentException.class);

		verify(parts, never()).saveAndFlush(any());
	}

	// update

	@Test
	void replacesEveryFieldOnUpdateAndMayRetireThePart() {
		asAdmin();
		Part existing = withId(5L, TestData.part().sku("OLD").build());
		when(parts.findById(5L)).thenReturn(Optional.of(existing));

		AdminPartResponse response = catalog.update(5L, new PartUpdateRequest("new-sku", " New name ",
				new BigDecimal("7"), new BigDecimal("14.5"), false));

		assertThat(response.sku()).isEqualTo("NEW-SKU");
		assertThat(response.name()).isEqualTo("New name");
		assertThat(response.purchasePrice()).isEqualByComparingTo("7.00");
		assertThat(response.salePrice()).isEqualByComparingTo("14.50");
		assertThat(response.active()).isFalse();
		verify(parts).flush();
	}

	@Test
	void doesNotTreatTheOwnSkuAsAClashOnUpdate() {
		asAdmin();
		Part existing = withId(5L, TestData.part().sku("SAME").build());
		when(parts.findById(5L)).thenReturn(Optional.of(existing));

		AdminPartResponse response = catalog.update(5L, new PartUpdateRequest("same", "Part", new BigDecimal("1"),
				new BigDecimal("2"), true));

		assertThat(response.sku()).isEqualTo("SAME");
		verify(parts, never()).findBySku(any());
	}

	@Test
	void refusesToTakeTheSkuOfAnotherPartOnUpdate() {
		asAdmin();
		Part existing = withId(5L, TestData.part().sku("MINE").build());
		Part other = withId(6L, TestData.part().sku("TAKEN").build());
		when(parts.findById(5L)).thenReturn(Optional.of(existing));
		when(parts.findBySku("TAKEN")).thenReturn(Optional.of(other));

		assertThatThrownBy(() -> catalog.update(5L, new PartUpdateRequest("taken", "Part", new BigDecimal("1"),
				new BigDecimal("2"), true)))
				.isInstanceOf(ConflictException.class)
				.hasMessage("A part with SKU TAKEN already exists.");

		assertThat(existing.getSku()).isEqualTo("MINE");
	}

	@Test
	void reportsAnUnknownPartAsNotFoundOnUpdateGetAndDelete() {
		asAdmin();
		when(parts.findById(9L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> catalog.update(9L, new PartUpdateRequest("A", "Part", new BigDecimal("1"),
				new BigDecimal("2"), true))).isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> catalog.get(9L)).isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> catalog.delete(9L)).isInstanceOf(ResourceNotFoundException.class);
	}

	// delete

	@Test
	void refusesToDeleteAPartThatLinesReferenceAndSuggestsDeactivating() {
		asAdmin();
		Part used = withId(3L, TestData.part().build());
		when(parts.findById(3L)).thenReturn(Optional.of(used));
		when(lineItems.existsByPartId(3L)).thenReturn(true);

		assertThatThrownBy(() -> catalog.delete(3L))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("cannot be deleted")
				.hasMessageContaining("deactivate");

		verify(parts, never()).delete(any());
	}

	@Test
	void deletesAPartThatNoLineReferences() {
		asAdmin();
		Part unused = withId(3L, TestData.part().build());
		when(parts.findById(3L)).thenReturn(Optional.of(unused));
		when(lineItems.existsByPartId(3L)).thenReturn(false);

		catalog.delete(3L);

		verify(parts).delete(unused);
		verify(parts).flush();
	}

	@Test
	void turnsALineThatAppearedConcurrentlyIntoAConflict() {
		asAdmin();
		Part part = withId(3L, TestData.part().build());
		when(parts.findById(3L)).thenReturn(Optional.of(part));
		doThrow(new DataIntegrityViolationException("fk_line_item_part")).when(parts).flush();

		assertThatThrownBy(() -> catalog.delete(3L))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining("cannot be deleted");
	}

	// role-appropriate responses

	@Test
	void givesAnAdminTheVariantWithThePurchasePrice() {
		asAdmin();
		when(parts.findById(4L)).thenReturn(Optional.of(withId(4L, TestData.part().purchasePrice("6.40")
				.salePrice("12.99").build())));

		PartResponse response = catalog.get(4L);

		assertThat(response).isInstanceOfSatisfying(AdminPartResponse.class, admin -> {
			assertThat(admin.purchasePrice()).isEqualByComparingTo("6.40");
			assertThat(admin.salePrice()).isEqualByComparingTo("12.99");
		});
	}

	@Test
	void givesAMechanicTheVariantWithoutThePurchasePrice() {
		asMechanic();
		when(parts.findById(4L)).thenReturn(Optional.of(withId(4L, TestData.part().purchasePrice("6.40")
				.salePrice("12.99").active(false).build())));

		PartResponse response = catalog.get(4L);

		assertThat(response).isInstanceOfSatisfying(MechanicPartResponse.class, mechanic -> {
			assertThat(mechanic.id()).isEqualTo(4L);
			assertThat(mechanic.sku()).isEqualTo("FLT-0001");
			assertThat(mechanic.salePrice()).isEqualByComparingTo("12.99");
			assertThat(mechanic.active()).isFalse();
		});
	}

	@Test
	void givesAMechanicOnlyTheMechanicVariantInAList() {
		asMechanic();
		Part part = withId(4L, TestData.part().build());
		when(parts.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(part), PageRequest.of(0, 20), 1));

		PageResponse<PartResponse> page = catalog.list(null, PageRequest.of(0, 20, Sort.by("sku")));

		assertThat(page.content()).hasSize(1).allSatisfy(item -> assertThat(item).isInstanceOf(MechanicPartResponse.class));
	}

	@Test
	void givesAnAdminTheAdminVariantInAListAndFiltersByActive() {
		asAdmin();
		Part part = withId(4L, TestData.part().build());
		when(parts.findByActive(any(Boolean.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(part)));

		PageResponse<PartResponse> page = catalog.list(true, PageRequest.of(0, 20, Sort.by("sku")));

		verify(parts).findByActive(true, PageRequest.of(0, 20, Sort.by("sku").and(Sort.by("id"))));
		assertThat(page.content()).hasSize(1).allSatisfy(item -> assertThat(item).isInstanceOf(AdminPartResponse.class));
	}

	@Test
	void listsEveryEntryWhenNoActiveFilterIsGiven() {
		asAdmin();
		when(parts.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

		catalog.list(null, PageRequest.of(0, 20, Sort.by("sku")));

		verify(parts).findAll(PageRequest.of(0, 20, Sort.by("sku").and(Sort.by("id"))));
		verify(parts, never()).findByActive(any(Boolean.class), any(Pageable.class));
	}

	@Test
	void theMechanicVariantDeclaresNoPurchasePriceAtAllSoItCannotLeakOne() {
		List<String> components = Arrays.stream(MechanicPartResponse.class.getRecordComponents())
				.map(RecordComponent::getName).toList();

		assertThat(components).containsExactly("id", "sku", "name", "salePrice", "active");
		assertThat(PartResponse.class.isSealed()).isTrue();
		assertThat(PartResponse.class.getPermittedSubclasses())
				.containsExactlyInAnyOrder(AdminPartResponse.class, MechanicPartResponse.class);
		assertThat(Arrays.stream(PartResponse.class.getMethods()).map(method -> method.getName()))
				.doesNotContain("purchasePrice");
	}

	// roles

	@Test
	void letsAMechanicReadButNotWrite() {
		asMechanic();

		assertThatThrownBy(() -> catalog.create(new PartCreateRequest("A", "Part", new BigDecimal("1"),
				new BigDecimal("2")))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> catalog.update(4L, new PartUpdateRequest("A", "Part", new BigDecimal("1"),
				new BigDecimal("2"), true))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> catalog.delete(4L)).isInstanceOf(AccessDeniedException.class);
		verify(parts, never()).saveAndFlush(any());
		verify(parts, never()).delete(any());
	}

	@Test
	void deniesACustomerEverythingAndReadsNothing() {
		when(actor.role()).thenReturn(Role.CUSTOMER);

		assertThatThrownBy(() -> catalog.get(1L)).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> catalog.list(null, PageRequest.of(0, 20))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> catalog.create(new PartCreateRequest("A", "Part", new BigDecimal("1"),
				new BigDecimal("2")))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> catalog.delete(1L)).isInstanceOf(AccessDeniedException.class);
		verify(parts, never()).findById(any());
		verify(parts, never()).findAll(any(Pageable.class));
	}

	private void asAdmin() {
		when(actor.role()).thenReturn(Role.ADMIN);
	}

	private void asMechanic() {
		when(actor.role()).thenReturn(Role.MECHANIC);
	}

	private static Part withId(Long id, Part part) {
		ReflectionTestUtils.setField(part, "id", id);
		return part;
	}

}
