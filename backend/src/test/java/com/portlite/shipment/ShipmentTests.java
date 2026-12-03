package com.portlite.shipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.portlite.common.BusinessException;
import com.portlite.identity.Role;
import com.portlite.shipment.ShipmentApi.NewShipment;
import org.junit.jupiter.api.Test;

/** 애그리거트 규칙 중 API로 닿지 않는 출처별 차이(plan.md 10장). */
class ShipmentTests {

	static final Duration DAY = Duration.ofHours(24);

	static final Actor OPERATOR = new Actor(ChangeSource.MANUAL, 3L, Role.OPERATOR);

	static final Actor CARRIER = new Actor(ChangeSource.CARRIER, null, null);

	static Shipment booked() {
		return Shipment.book(new NewShipment(1, 1, "KRPUS", "USLAX", LocalDate.parse("2026-12-10"), 14, "FCL",
				List.of(), null, null), Instant.parse("2026-12-01T00:00:00Z"));
	}

	@Test
	void 운영자의_ETA_연기는_사유가_필요하고_선사_연기는_사유_없이_된다() {
		Instant now = Instant.parse("2026-12-02T00:00:00Z");
		Instant later = Instant.parse("2026-12-27T00:00:00Z");

		assertThatThrownBy(() -> booked().plan(MilestoneCode.ARRIVAL, later, null, null, OPERATOR, now, DAY))
			.isInstanceOfSatisfying(BusinessException.class,
					e -> assertThat(e.getCode()).isEqualTo("DELAY_REASON_REQUIRED"));

		Shipment shipment = booked();
		shipment.plan(MilestoneCode.ARRIVAL, later, null, null, CARRIER, now, DAY);
		assertThat(shipment.latestEta).isEqualTo(later);
		assertThat(shipment.delayed).isTrue();
		assertThat(shipment.milestones.get(MilestoneCode.ARRIVAL).updatedSource).isEqualTo(ChangeSource.CARRIER);
	}

	@Test
	void 선사의_늦은_출항_기록도_사유_없이_된다() {
		Instant late = Instant.parse("2026-12-12T00:00:00Z");
		Instant now = Instant.parse("2026-12-13T00:00:00Z");

		assertThatThrownBy(() -> booked().recordActual(MilestoneCode.DEPARTURE, late, null, null, OPERATOR, now, DAY))
			.isInstanceOf(BusinessException.class);

		Shipment shipment = booked();
		shipment.recordActual(MilestoneCode.DEPARTURE, late, null, null, CARRIER, now, DAY);
		assertThat(shipment.status).isEqualTo(ShipmentStatus.DEPARTED);
	}

}
