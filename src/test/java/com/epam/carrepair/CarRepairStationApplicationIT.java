package com.epam.carrepair;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.TimeZone;

import com.epam.carrepair.security.AccountUserDetailsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class CarRepairStationApplicationIT {

	@Autowired
	private Clock clock;

	@Autowired
	private UserDetailsService userDetailsService;

	@Test
	void contextLoadsWithUtcClock() {
		assertThat(clock.getZone()).isEqualTo(ZoneOffset.UTC);
	}

	@Test
	void pinsTheJvmDefaultTimeZoneToUtc() {
		assertThat(TimeZone.getDefault().getID()).isEqualTo("UTC");
	}

	@Test
	void doesNotCreateTheGeneratedDefaultUser() {
		assertThat(userDetailsService).isInstanceOf(AccountUserDetailsService.class);
		assertThatThrownBy(() -> userDetailsService.loadUserByUsername("user"))
				.isInstanceOf(UsernameNotFoundException.class);
	}

}
