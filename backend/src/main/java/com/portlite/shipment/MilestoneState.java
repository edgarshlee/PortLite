package com.portlite.shipment;

import java.time.Duration;
import java.time.Instant;

/** 단계 상태(plan.md 4장). 조회 시각 기준으로 계산하며 저장하지 않는다. */
public enum MilestoneState {

	DONE, SKIPPED, OVERDUE, UPCOMING;

	/**
	 * @param laterDone 뒤 단계 중 실제일이 있는 것이 있는가
	 * @param active 취소되지 않은 선적인가(취소된 선적은 OVERDUE로 보지 않는다)
	 */
	static MilestoneState of(Instant plannedAt, Instant actualAt, boolean laterDone, boolean active, Instant now,
			Duration threshold) {
		if (actualAt != null) {
			return DONE;
		}
		if (laterDone) {
			return SKIPPED;
		}
		if (active && plannedAt != null && now.isAfter(plannedAt.plus(threshold))) {
			return OVERDUE;
		}
		return UPCOMING;
	}

	/** 늦은 완료: 실제일이 기준선 + 기준값을 넘었다. 정확히 기준값만큼은 정상 */
	static boolean late(Instant originalPlannedAt, Instant actualAt, Duration threshold) {
		return actualAt != null && originalPlannedAt != null && actualAt.isAfter(originalPlannedAt.plus(threshold));
	}

}
