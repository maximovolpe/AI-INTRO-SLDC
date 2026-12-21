package com.epam.carrepair.service.dto;

import com.epam.carrepair.domain.Role;

/** A login as shown to an administrator. The password hash is never part of a response. */
public record EmployeeAccountResponse(Long id, String username, Role role, boolean enabled) {
}
