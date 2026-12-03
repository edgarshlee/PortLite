package com.portlite.shipment;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 지연 판정 기준값(plan.md 4장). ETA 지연·단계 OVERDUE·늦은 완료가 함께 쓴다. */
@ConfigurationProperties("portlite")
record DelayProperties(Duration delayThreshold) {

	DelayProperties {
		if (delayThreshold == null) {
			delayThreshold = Duration.ofHours(24);
		}
	}

}
