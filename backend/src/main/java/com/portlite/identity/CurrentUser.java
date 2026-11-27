package com.portlite.identity;

import org.springframework.security.oauth2.jwt.Jwt;

/** 요청한 사용자. 다른 모듈은 이 타입으로 소유권과 역할을 검사한다. */
public record CurrentUser(long id, Role role) {

	public static CurrentUser from(Jwt jwt) {
		return new CurrentUser(Long.parseLong(jwt.getSubject()), Role.valueOf(jwt.getClaimAsString(TokenService.ROLE_CLAIM)));
	}

	public boolean isOperator() {
		return role == Role.OPERATOR;
	}

	/** 운영자는 전체, 화주는 본인 소유 리소스만 볼 수 있다. */
	public boolean canView(long ownerId) {
		return isOperator() || id == ownerId;
	}

}
