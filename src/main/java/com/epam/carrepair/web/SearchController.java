package com.epam.carrepair.web;

import java.util.Set;

import com.epam.carrepair.service.SearchService;
import com.epam.carrepair.service.dto.SearchResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/search")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Search", description = "Global search over customers and vehicles (ADMIN only)")
public class SearchController {

	private static final String PROBLEM_JSON = "application/problem+json";

	private final SearchService searchService;

	@GetMapping
	@Operation(summary = "Search customers and vehicles", description = "The text is trimmed and needs 2 to 100 "
			+ "characters. Vehicles match when their VIN or license plate starts with the text (case-insensitive). "
			+ "Customers match by phone when the text contains a digit: the stored number must start with the text "
			+ "without spaces, dashes and parentheses, and text without a leading + is also matched against numbers "
			+ "stored with +; a national number does not find a number stored with a country code. Otherwise customers "
			+ "match when their name contains the text (case-insensitive). Deleted customers and vehicles are never "
			+ "returned. Both lists are paged with the same page and size; customers are ordered by name, vehicles by "
			+ "VIN.")
	@ApiResponse(responseCode = "200", description = "Matching customers and vehicles")
	@ApiResponse(responseCode = "400", description = "Text missing, too short or too long, or invalid paging",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	public SearchResponse search(
			@Parameter(description = "Search text: name fragment, phone, VIN or plate prefix") @RequestParam(required = false) String q,
			@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
		return searchService.search(q, PageRequests.of(page, size, null, Set.of(), Sort.unsorted()));
	}

}
