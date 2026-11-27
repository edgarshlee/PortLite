package com.portlite.identity;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class AuthController {

	private final UserRepository users;

	private final PasswordEncoder passwordEncoder;

	private final TokenService tokens;

	/** 없는 계정에도 같은 비용의 비교를 해서 응답 시간으로 계정 존재 여부가 드러나지 않게 한다. */
	private final String dummyHash;

	AuthController(UserRepository users, PasswordEncoder passwordEncoder, TokenService tokens) {
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.tokens = tokens;
		this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
	}

	@PostMapping("/auth/login")
	LoginResponse login(@Valid @RequestBody LoginRequest request) {
		Optional<User> user = users.findByEmail(request.email().trim().toLowerCase(Locale.ROOT));
		boolean matches = passwordEncoder.matches(request.password(), user.map(User::getPasswordHash).orElse(dummyHash));
		if (user.isEmpty() || !matches) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다.");
		}
		return new LoginResponse(tokens.issue(user.get()), "Bearer", tokens.ttlSeconds(), UserResponse.from(user.get()));
	}

	@GetMapping("/me")
	UserResponse me(@AuthenticationPrincipal Jwt jwt) {
		return users.findById(Long.valueOf(jwt.getSubject()))
			.map(UserResponse::from)
			// 토큰 발급 후 계정이 삭제된 경우
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
	}

	record LoginRequest(@NotBlank String email, @NotBlank String password) {
	}

	record LoginResponse(String accessToken, String tokenType, long expiresIn, UserResponse user) {
	}

	record UserResponse(long id, String email, Role role, String companyName) {

		static UserResponse from(User user) {
			return new UserResponse(user.getId(), user.getEmail(), user.getRole(), user.getCompanyName());
		}

	}

}
