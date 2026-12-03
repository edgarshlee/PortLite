package com.portlite.shipment;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

import com.portlite.identity.Role;

/** 선적 마일스톤 한 단계의 현재 값과 마지막 변경 요약. 변경은 Shipment 메서드로만 한다. */
@Entity
class ShipmentMilestone {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;

	@Enumerated(EnumType.STRING)
	MilestoneCode code;

	/** 기준선. 처음 예정일이 들어갈 때 한 번 정해진다 */
	Instant originalPlannedAt;

	Instant plannedAt;

	Instant actualAt;

	@Enumerated(EnumType.STRING)
	ChangeSource updatedSource;

	Long updatedBy;

	@Enumerated(EnumType.STRING)
	Role updatedByRole;

	Instant updatedAt;

	@Enumerated(EnumType.STRING)
	DelayReason reasonCode;

	String note;

	protected ShipmentMilestone() {
	}

	ShipmentMilestone(MilestoneCode code) {
		this.code = code;
	}

	void touch(Actor actor, Instant now, DelayReason reason, String note) {
		updatedSource = actor.source();
		updatedBy = actor.userId();
		updatedByRole = actor.role();
		updatedAt = now;
		reasonCode = reason;
		this.note = note;
	}

}
