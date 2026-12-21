package com.epam.carrepair.web;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageRequestsTest {

	private static final Set<String> ALLOWED = Set.of("fullName", "createdAt");
	private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "createdAt");

	@Test
	void appliesDefaultsWhenNothingIsRequested() {
		Pageable pageable = PageRequests.of(null, null, null, ALLOWED, DEFAULT_SORT);

		assertThat(pageable.getPageNumber()).isZero();
		assertThat(pageable.getPageSize()).isEqualTo(20);
		assertThat(pageable.getSort()).isEqualTo(DEFAULT_SORT);
	}

	@Test
	void usesTheDefaultSortForABlankSortParameter() {
		Pageable pageable = PageRequests.of(null, null, "   ", ALLOWED, DEFAULT_SORT);

		assertThat(pageable.getSort()).isEqualTo(DEFAULT_SORT);
	}

	@Test
	void acceptsAnExplicitPageAndSize() {
		Pageable pageable = PageRequests.of(3, 50, null, ALLOWED, DEFAULT_SORT);

		assertThat(pageable.getPageNumber()).isEqualTo(3);
		assertThat(pageable.getPageSize()).isEqualTo(50);
	}

	@Test
	void acceptsTheMaximumSizeUnchanged() {
		assertThat(PageRequests.of(0, 100, null, ALLOWED, DEFAULT_SORT).getPageSize()).isEqualTo(100);
	}

	@Test
	void acceptsASizeOfOne() {
		assertThat(PageRequests.of(0, 1, null, ALLOWED, DEFAULT_SORT).getPageSize()).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(ints = { 101, 1000, Integer.MAX_VALUE })
	void clampsASizeAboveTheMaximumToOneHundred(int size) {
		assertThat(PageRequests.of(0, size, null, ALLOWED, DEFAULT_SORT).getPageSize()).isEqualTo(100);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, -1, -100, Integer.MIN_VALUE })
	void rejectsASizeBelowOne(int size) {
		assertThatThrownBy(() -> PageRequests.of(0, size, null, ALLOWED, DEFAULT_SORT))
				.isInstanceOf(InvalidPagingException.class)
				.hasMessageContaining("size")
				.extracting(ex -> ((InvalidPagingException) ex).getField()).isEqualTo("size");
	}

	@ParameterizedTest
	@ValueSource(ints = { -1, -50, Integer.MIN_VALUE })
	void rejectsANegativePage(int page) {
		assertThatThrownBy(() -> PageRequests.of(page, 20, null, ALLOWED, DEFAULT_SORT))
				.isInstanceOf(InvalidPagingException.class)
				.extracting(ex -> ((InvalidPagingException) ex).getField()).isEqualTo("page");
	}

	@Test
	void sortsAscendingWhenNoDirectionIsGiven() {
		Pageable pageable = PageRequests.of(0, 20, "fullName", ALLOWED, DEFAULT_SORT);

		assertThat(pageable.getSort()).isEqualTo(Sort.by(Sort.Direction.ASC, "fullName"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "fullName,desc", "fullName,DESC", " fullName , desc " })
	void sortsDescendingWhenRequested(String sort) {
		Pageable pageable = PageRequests.of(0, 20, sort, ALLOWED, DEFAULT_SORT);

		assertThat(pageable.getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "fullName"));
	}

	@Test
	void sortsAscendingWhenAscIsGiven() {
		Pageable pageable = PageRequests.of(0, 20, "createdAt,asc", ALLOWED, DEFAULT_SORT);

		assertThat(pageable.getSort()).isEqualTo(Sort.by(Sort.Direction.ASC, "createdAt"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "password", "id", "FULLNAME", "fullName;drop table customer", ",desc", "a.b" })
	void rejectsAFieldOutsideTheWhitelist(String sort) {
		assertThatThrownBy(() -> PageRequests.of(0, 20, sort, ALLOWED, DEFAULT_SORT))
				.isInstanceOf(InvalidPagingException.class)
				.extracting(ex -> ((InvalidPagingException) ex).getField()).isEqualTo("sort");
	}

	@ParameterizedTest
	@ValueSource(strings = { "fullName,up", "fullName,descending", "fullName,asc,createdAt,desc", "fullName,asc,desc" })
	void rejectsAnUnknownDirectionOrTooManyParts(String sort) {
		assertThatThrownBy(() -> PageRequests.of(0, 20, sort, ALLOWED, DEFAULT_SORT))
				.isInstanceOf(InvalidPagingException.class)
				.extracting(ex -> ((InvalidPagingException) ex).getField()).isEqualTo("sort");
	}

	@Test
	void namesTheAllowedFieldsInTheRejectionMessage() {
		assertThatThrownBy(() -> PageRequests.of(0, 20, "id", ALLOWED, DEFAULT_SORT))
				.hasMessageContaining("createdAt")
				.hasMessageContaining("fullName");
	}

}
