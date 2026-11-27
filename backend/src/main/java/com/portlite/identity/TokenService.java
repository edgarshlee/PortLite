package com.portlite.identity;

import java.time.Instant;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

@Service
class TokenService {

	static final String ISSUER = "portlite";

	static final String ROLE_CLAIM = "role";

	static final MacAlgorithm SIGNING_ALGORITHM = MacAlgorithm.HS256;

	private final JwtEncoder encoder;

	private final JwtProperties properties;

	TokenService(JwtEncoder encoder, JwtProperties properties) {
		this.encoder = encoder;
		this.properties = properties;
	}

	String issue(User user) {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(ISSUER)
			.subject(user.getId().toString())
			.issuedAt(now)
			.expiresAt(now.plus(properties.ttl()))
			.claim(ROLE_CLAIM, user.getRole().name())
			.build();
		return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(SIGNING_ALGORITHM).build(), claims))
			.getTokenValue();
	}

	long ttlSeconds() {
		return properties.ttl().toSeconds();
	}

}
