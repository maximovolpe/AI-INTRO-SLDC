package com.epam.carrepair.security;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.UserAccount;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * Login view of a {@link UserAccount}: only plain values, so no entity or lazy association escapes the loader.
 * Used to authenticate and to fill the token claims; it is not the principal of later requests.
 */
public final class AccountUserDetails implements UserDetails {

	public static final String ROLE_PREFIX = "ROLE_";

	private final String username;
	private final String passwordHash;
	private final Long accountId;
	private final Role role;
	private final Long employeeId;
	private final Long customerId;
	private final boolean enabled;

	public AccountUserDetails(String username, String passwordHash, Long accountId, Role role, Long employeeId,
			Long customerId, boolean enabled) {
		this.username = Objects.requireNonNull(username, "username");
		this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
		this.accountId = Objects.requireNonNull(accountId, "accountId");
		this.role = Objects.requireNonNull(role, "role");
		this.employeeId = employeeId;
		this.customerId = customerId;
		this.enabled = enabled;
	}

	static AccountUserDetails from(UserAccount account) {
		Long employeeId = account.getEmployee() == null ? null : account.getEmployee().getId();
		return new AccountUserDetails(account.getUsername(), account.getPasswordHash(), account.getId(),
				account.getRole(), employeeId, account.getCustomerId(), account.isEnabled());
	}

	public Long getAccountId() {
		return accountId;
	}

	public Role getRole() {
		return role;
	}

	public Long getEmployeeId() {
		return employeeId;
	}

	public Long getCustomerId() {
		return customerId;
	}

	@Override
	public Collection<? extends GrantedAuthority> getAuthorities() {
		return List.of(new SimpleGrantedAuthority(ROLE_PREFIX + role.name()));
	}

	@Override
	public String getPassword() {
		return passwordHash;
	}

	@Override
	public String getUsername() {
		return username;
	}

	@Override
	public boolean isEnabled() {
		return enabled;
	}

	@Override
	public String toString() {
		return "AccountUserDetails[username=" + username + ", accountId=" + accountId + ", role=" + role
				+ ", enabled=" + enabled + "]";
	}

}
