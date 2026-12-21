package com.epam.carrepair.web;

import java.util.Set;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * The paging rules shared by the work order list and the customer and vehicle histories: newest intake first unless
 * the caller sorts by {@code intakeDate}, {@code status} or {@code total}. All three are values every caller who can
 * read an order already sees, so sorting cannot reveal anything the response does not.
 */
final class WorkOrderPaging {

	static final String SORT_DESCRIPTION = "Sort by intakeDate, status or total (default intakeDate,desc).";

	private static final Set<String> SORT_FIELDS = Set.of("intakeDate", "status", "total");
	private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "intakeDate");

	private WorkOrderPaging() {
	}

	static Pageable of(Integer page, Integer size, String sort) {
		return PageRequests.of(page, size, sort, SORT_FIELDS, DEFAULT_SORT);
	}

}
