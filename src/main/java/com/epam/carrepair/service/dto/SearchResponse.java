package com.epam.carrepair.service.dto;

/**
 * Result of the global search: matching customers and matching vehicles, each paged with the same {@code page} and
 * {@code size} parameters (Assumption 19). Soft-deleted customers and vehicles never appear.
 */
public record SearchResponse(PageResponse<SearchCustomerResult> customers, PageResponse<SearchVehicleResult> vehicles) {
}
