package com.portlite;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/** 모듈 간 순환 참조와 내부 패키지 접근을 막는다. */
class ModularityTests {

	@Test
	void verifiesModuleBoundaries() {
		ApplicationModules.of(BackendApplication.class).verify();
	}

}
