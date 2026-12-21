package com.epam.carrepair.web;

import com.epam.carrepair.security.JwtService.IssuedToken;
import com.epam.carrepair.security.LoginService;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.web.dto.CurrentUserResponse;
import com.epam.carrepair.web.dto.LoginRequest;
import com.epam.carrepair.web.dto.LoginResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "Login and the identity of the caller")
public class AuthController {

	private static final String PROBLEM_JSON = "application/problem+json";

	private final LoginService loginService;
	private final CurrentActor currentActor;

	@PostMapping("/login")
	@SecurityRequirements
	@Operation(summary = "Log in", description = "Exchanges a username and password for a bearer access token. "
			+ "Unknown users, wrong passwords and disabled accounts all get the same 401 answer.")
	@ApiResponse(responseCode = "200", description = "Token issued")
	@ApiResponse(responseCode = "400", description = "Missing or oversized username or password",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Invalid credentials or disabled account",
			content = @Content(mediaType = PROBLEM_JSON))
	public LoginResponse login(@Valid @RequestBody LoginRequest request) {
		IssuedToken token = loginService.login(request.username(), request.password());
		return new LoginResponse(token.accessToken(), token.tokenType(), token.expiresIn(), token.username(),
				token.role());
	}

	@GetMapping("/me")
	@Operation(summary = "Current user", description = "Role and ids of the account the bearer token belongs to.")
	@ApiResponse(responseCode = "200", description = "The caller")
	@ApiResponse(responseCode = "401", description = "Missing, expired or invalid token",
			content = @Content(mediaType = PROBLEM_JSON))
	public CurrentUserResponse me() {
		return new CurrentUserResponse(currentActor.username(), currentActor.role(), currentActor.accountId(),
				currentActor.employeeId(), currentActor.customerId());
	}

}
