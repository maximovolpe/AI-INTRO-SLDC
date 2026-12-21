package com.epam.carrepair.service.dto;

import java.util.List;
import java.util.function.Function;

import org.springframework.data.domain.Page;

/**
 * The envelope of every collection endpoint. {@code page} is zero-based.
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

	public PageResponse {
		content = List.copyOf(content);
	}

	public static <T> PageResponse<T> from(Page<T> page) {
		return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(),
				page.getTotalPages());
	}

	/**
	 * Maps entities to DTOs inside the service while keeping the paging metadata of the repository result.
	 */
	public static <S, T> PageResponse<T> from(Page<S> page, Function<? super S, ? extends T> mapper) {
		List<T> mapped = page.getContent().stream().<T>map(mapper).toList();
		return new PageResponse<>(mapped, page.getNumber(), page.getSize(), page.getTotalElements(),
				page.getTotalPages());
	}

}
