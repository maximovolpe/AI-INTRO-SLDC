package com.epam.carrepair.security;

import com.epam.carrepair.repository.UserAccountRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Loads a login from the database. A disabled account is returned with {@code isEnabled() == false}, which the
 * authentication provider rejects before it checks the password.
 */
@Service
@RequiredArgsConstructor
public class AccountUserDetailsService implements UserDetailsService {

	private final UserAccountRepository accounts;

	@Override
	public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
		return accounts.findByUsername(username)
				.map(AccountUserDetails::from)
				.orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
	}

}
