package com.epam.carrepair.service.dto;

/** A customer found by the search; {@code id} leads to the customer card. */
public record SearchCustomerResult(Long id, String fullName, String phone, String email) {
}
