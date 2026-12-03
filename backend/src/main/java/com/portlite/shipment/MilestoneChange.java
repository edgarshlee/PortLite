package com.portlite.shipment;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.portlite.identity.Role;

/** 마일스톤·마감 변경 이력 한 행. 추가만 한다. */
@Entity
@Table(name = "shipment_milestone_change")
class MilestoneChange {

	enum ChangeType {
		PLAN, ACTUAL, UNDO
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;

	@Column(name = "shipment_id", insertable = false, updatable = false)
	Long shipmentId;

	/** MilestoneCode 이름 또는 DOC_CUTOFF, CARGO_CUTOFF */
	String subject;

	@Enumerated(EnumType.STRING)
	ChangeType changeType;

	Instant beforeAt;

	Instant afterAt;

	@Enumerated(EnumType.STRING)
	DelayReason reasonCode;

	String note;

	@Enumerated(EnumType.STRING)
	ChangeSource source;

	Long changedBy;

	@Enumerated(EnumType.STRING)
	Role changedByRole;

	Instant changedAt;

	protected MilestoneChange() {
	}

	MilestoneChange(String subject, ChangeType changeType, Instant beforeAt, Instant afterAt, DelayReason reasonCode,
			String note, Actor actor, Instant changedAt) {
		this.subject = subject;
		this.changeType = changeType;
		this.beforeAt = beforeAt;
		this.afterAt = afterAt;
		this.reasonCode = reasonCode;
		this.note = note;
		this.source = actor.source();
		this.changedBy = actor.userId();
		this.changedByRole = actor.role();
		this.changedAt = changedAt;
	}

}
