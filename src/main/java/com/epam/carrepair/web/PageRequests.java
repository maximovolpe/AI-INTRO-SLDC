package com.epam.carrepair.web;

import java.util.Locale;
import java.util.Set;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Turns the {@code page}, {@code size} and {@code sort} query parameters into a {@link Pageable}.
 *
 * <ul>
 * <li>{@code page} is zero-based and defaults to 0; a negative value is rejected.</li>
 * <li>{@code size} defaults to {@value #DEFAULT_SIZE}; zero or a negative value is rejected, a value above
 * {@value #MAX_SIZE} is clamped to {@value #MAX_SIZE} (the response reports the size actually used).</li>
 * <li>{@code sort} is {@code field} or {@code field,asc|desc} (ascending by default); only fields of the endpoint's
 * whitelist are accepted, anything else is rejected. A missing value uses the endpoint's default sort.</li>
 * </ul>
 *
 * Rejections throw {@link InvalidPagingException}, which the exception handler turns into a 400.
 */
public final class PageRequests {

	public static final int DEFAULT_SIZE = 20;
	public static final int MAX_SIZE = 100;

	private PageRequests() {
	}

	/**
	 * @param page              requested page or {@code null}
	 * @param size              requested size or {@code null}
	 * @param sort              requested sort or {@code null}/blank
	 * @param allowedSortFields entity property names the client may sort by
	 * @param defaultSort       sort used when the client sends none
	 */
	public static Pageable of(Integer page, Integer size, String sort, Set<String> allowedSortFields,
			Sort defaultSort) {
		return PageRequest.of(resolvePage(page), resolveSize(size), resolveSort(sort, allowedSortFields, defaultSort));
	}

	private static int resolvePage(Integer page) {
		if (page == null) {
			return 0;
		}
		if (page < 0) {
			throw new InvalidPagingException("page", "page must not be negative");
		}
		return page;
	}

	private static int resolveSize(Integer size) {
		if (size == null) {
			return DEFAULT_SIZE;
		}
		if (size < 1) {
			throw new InvalidPagingException("size", "size must be at least 1");
		}
		return Math.min(size, MAX_SIZE);
	}

	private static Sort resolveSort(String sort, Set<String> allowedSortFields, Sort defaultSort) {
		if (sort == null || sort.isBlank()) {
			return defaultSort;
		}
		String[] parts = sort.split(",", -1);
		if (parts.length > 2) {
			throw new InvalidPagingException("sort", "sort must be 'field' or 'field,asc|desc'");
		}
		String field = parts[0].trim();
		if (!allowedSortFields.contains(field)) {
			throw new InvalidPagingException("sort", "sort field must be one of " + allowedSortFields.stream().sorted().toList());
		}
		return Sort.by(parseDirection(parts.length == 2 ? parts[1].trim() : ""), field);
	}

	private static Sort.Direction parseDirection(String direction) {
		if (direction.isEmpty() || "asc".equals(direction.toLowerCase(Locale.ROOT))) {
			return Sort.Direction.ASC;
		}
		if ("desc".equals(direction.toLowerCase(Locale.ROOT))) {
			return Sort.Direction.DESC;
		}
		throw new InvalidPagingException("sort", "sort direction must be asc or desc");
	}

}
