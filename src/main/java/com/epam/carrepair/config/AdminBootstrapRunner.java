package com.epam.carrepair.config;

import java.math.BigDecimal;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.EmployeeService;
import com.epam.carrepair.service.dto.EmployeeAccountRequest;
import com.epam.carrepair.service.dto.EmployeeCreateRequest;
import com.epam.carrepair.service.dto.EmployeeResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * Creates the first ADMIN employee and login on a system that has no login at all, so nobody needs database access to
 * get in. The credentials come from {@link BootstrapProperties}; the password is hashed by the employee service and
 * never logged. When any login exists the runner does nothing, so it cannot reset or add an administrator later.
 */
@Component
@EnableConfigurationProperties(BootstrapProperties.class)
@RequiredArgsConstructor
public class AdminBootstrapRunner implements ApplicationRunner {

	private static final Logger LOG = LoggerFactory.getLogger(AdminBootstrapRunner.class);

	private final BootstrapProperties properties;
	private final UserAccountRepository accounts;
	private final EmployeeService employeeService;

	@Override
	public void run(ApplicationArguments args) {
		if (accounts.count() > 0) {
			LOG.debug("Logins exist already; no bootstrap administrator is created");
			return;
		}
		if (!properties.isConfigured()) {
			LOG.warn("No login exists and no bootstrap administrator is configured: set app.bootstrap.admin.username "
					+ "and app.bootstrap.admin.password (BOOTSTRAP_ADMIN_USERNAME, BOOTSTRAP_ADMIN_PASSWORD) or nobody "
					+ "can sign in");
			return;
		}
		try {
			EmployeeResponse admin = employeeService.create(new EmployeeCreateRequest(properties.fullName(), Role.ADMIN,
					BigDecimal.ZERO, null, new EmployeeAccountRequest(properties.username(), properties.password())));
			LOG.info("Bootstrap administrator '{}' created as employee {}", properties.username(), admin.id());
		}
		catch (ConflictException | DataIntegrityViolationException ex) {
			// Another instance that started at the same moment won the race for the username.
			LOG.info("Bootstrap administrator was created concurrently; nothing to do");
		}
	}

}
