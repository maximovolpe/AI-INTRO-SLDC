package com.epam.carrepair.config;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import com.epam.carrepair.service.dto.EmployeeAccountRequest;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The first administrator under {@code app.bootstrap.admin}, read from the environment ({@code BOOTSTRAP_ADMIN_USERNAME},
 * {@code BOOTSTRAP_ADMIN_PASSWORD}, {@code BOOTSTRAP_ADMIN_FULL_NAME}). Blank values mean "not configured", so there is
 * no default credential outside the {@code dev} profile. Values that are set but unusable fail the binding, and with it
 * the application start. The password is never part of {@link #toString()}.
 *
 * @param username unique login name, same rules as every employee login
 * @param password at least {@value EmployeeAccountRequest#MIN_PASSWORD_LENGTH} characters
 * @param fullName display name of the administrator's employee record
 */
@ConfigurationProperties(prefix = "app.bootstrap.admin")
public record BootstrapProperties(String username, String password, @DefaultValue("Administrator") String fullName) {

	private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._@-]{3,100}");

	public BootstrapProperties {
		username = blankToNull(username);
		// Not stripped: whitespace is part of a password.
		password = password == null || password.isBlank() ? null : password;
		fullName = blankToNull(fullName) == null ? "Administrator" : fullName.strip();
		if (fullName.length() > 200) {
			throw new IllegalArgumentException("app.bootstrap.admin.full-name must be at most 200 characters");
		}
		if (username != null && !USERNAME.matcher(username).matches()) {
			throw new IllegalArgumentException("app.bootstrap.admin.username must be 3 to 100 characters: letters, "
					+ "digits and . _ @ -");
		}
		if (password != null && (password.length() < EmployeeAccountRequest.MIN_PASSWORD_LENGTH
				|| password.getBytes(StandardCharsets.UTF_8).length > EmployeeAccountRequest.MAX_PASSWORD_BYTES)) {
			throw new IllegalArgumentException("app.bootstrap.admin.password must be at least "
					+ EmployeeAccountRequest.MIN_PASSWORD_LENGTH + " characters and at most "
					+ EmployeeAccountRequest.MAX_PASSWORD_BYTES + " bytes (set BOOTSTRAP_ADMIN_PASSWORD)");
		}
	}

	/** Both a username and a password are present. */
	public boolean isConfigured() {
		return username != null && password != null;
	}

	@Override
	public String toString() {
		return "BootstrapProperties[username=" + username + ", password=" + (password == null ? "<unset>" : "<redacted>")
				+ ", fullName=" + fullName + "]";
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

}
