package com.portlite.identity;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("portlite.jwt")
record JwtProperties(String secret, Duration ttl) {

	JwtProperties {
		// HS256 키는 256비트 이상이어야 한다
		if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
			throw new IllegalStateException("portlite.jwt.secret은 32바이트 이상이어야 합니다.");
		}
		if (ttl == null || ttl.isNegative() || ttl.isZero()) {
			throw new IllegalStateException("portlite.jwt.ttl은 0보다 커야 합니다.");
		}
	}

	SecretKey secretKey() {
		return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
	}

}
