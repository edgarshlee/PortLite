package com.portlite.shipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

/** plan.md 4장 판정 경계. 정확히 기준값만큼은 정상, 넘으면 지연 */
class MilestoneStateTests {

	static final Duration DAY = Duration.ofHours(24);

	static final Instant PLANNED = Instant.parse("2026-12-10T00:00:00Z");

	@Test
	void 실제일이_있으면_DONE이고_기준선_24시간까지는_늦지_않다() {
		Instant onEdge = PLANNED.plus(DAY);
		assertThat(MilestoneState.of(PLANNED, onEdge, false, true, onEdge, DAY)).isEqualTo(MilestoneState.DONE);
		assertThat(MilestoneState.late(PLANNED, onEdge, DAY)).isFalse();
		assertThat(MilestoneState.late(PLANNED, onEdge.plusSeconds(1), DAY)).isTrue();
	}

	@Test
	void 기준선이나_실제일이_없으면_늦은_완료가_아니다() {
		assertThat(MilestoneState.late(null, PLANNED, DAY)).isFalse();
		assertThat(MilestoneState.late(PLANNED, null, DAY)).isFalse();
	}

	@Test
	void 예정일_24시간이_넘게_지나야_OVERDUE다() {
		Instant onEdge = PLANNED.plus(DAY);
		assertThat(MilestoneState.of(PLANNED, null, false, true, onEdge, DAY)).isEqualTo(MilestoneState.UPCOMING);
		assertThat(MilestoneState.of(PLANNED, null, false, true, onEdge.plusSeconds(1), DAY))
			.isEqualTo(MilestoneState.OVERDUE);
	}

	@Test
	void 뒤_단계가_완료되면_빈_앞_단계는_SKIPPED다() {
		Instant later = PLANNED.plus(Duration.ofDays(5));
		assertThat(MilestoneState.of(PLANNED, null, true, true, later, DAY)).isEqualTo(MilestoneState.SKIPPED);
	}

	@Test
	void 예정일이_없거나_취소된_선적이면_UPCOMING이다() {
		Instant later = PLANNED.plus(Duration.ofDays(5));
		assertThat(MilestoneState.of(null, null, false, true, later, DAY)).isEqualTo(MilestoneState.UPCOMING);
		assertThat(MilestoneState.of(PLANNED, null, false, false, later, DAY)).isEqualTo(MilestoneState.UPCOMING);
	}

}
