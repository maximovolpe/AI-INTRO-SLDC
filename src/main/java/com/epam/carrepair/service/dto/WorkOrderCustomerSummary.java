package com.epam.carrepair.service.dto;

/** The customer of an order as shown on it: name only, no contact data. {@code deleted} marks a soft-deleted customer. */
public record WorkOrderCustomerSummary(Long id, String fullName, boolean deleted) {
}
