package com.epam.carrepair.service.dto;

/** The login of a customer as shown to an administrator. The password hash is never part of a response. */
public record CustomerAccountResponse(Long id, String username, boolean enabled) {
}
