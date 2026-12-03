package com.portlite.shipment;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.portlite.identity.CurrentUser;
import com.portlite.identity.Role;
import com.portlite.shipment.MilestoneChange.ChangeType;
import com.portlite.shipment.ShipmentService.ShipmentResponse;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 마일스톤 명령·이력 조회. 명령은 선적 행을 잠근 뒤 애그리거트 메서드를 부른다(plan.md 6장). */
@Service
class MilestoneService {

	private final ShipmentRepository shipments;

	private final MilestoneChangeRepository changes;

	private final Duration threshold;

	MilestoneService(ShipmentRepository shipments, MilestoneChangeRepository changes, DelayProperties delay) {
		this.shipments = shipments;
		this.changes = changes;
		this.threshold = delay.delayThreshold();
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	ShipmentResponse plan(CurrentUser user, long id, MilestoneCode code, Instant plannedAt, DelayReason reason,
			String note) {
		Shipment shipment = lock(id);
		Instant now = now();
		shipment.plan(code, plannedAt, reason, note, Actor.manual(user), now, threshold);
		return ShipmentResponse.from(shipment, now, threshold);
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	ShipmentResponse recordActual(CurrentUser user, long id, MilestoneCode code, Instant actualAt, DelayReason reason,
			String note) {
		Shipment shipment = lock(id);
		Instant now = now();
		shipment.recordActual(code, actualAt, reason, note, Actor.manual(user), now, threshold);
		return ShipmentResponse.from(shipment, now, threshold);
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	ShipmentResponse undo(CurrentUser user, long id, MilestoneCode code, String note) {
		Shipment shipment = lock(id);
		Instant now = now();
		shipment.undoActual(code, note, Actor.manual(user), now, threshold);
		return ShipmentResponse.from(shipment, now, threshold);
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	ShipmentResponse changeCutoffs(CurrentUser user, long id, Instant docCutoffAt, Instant cargoCutoffAt) {
		Shipment shipment = lock(id);
		Instant now = now();
		shipment.changeCutoffs(docCutoffAt, cargoCutoffAt, Actor.manual(user), now);
		return ShipmentResponse.from(shipment, now, threshold);
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	List<MilestoneChangeResponse> changes(CurrentUser user, long id) {
		shipments.findById(id).filter(s -> user.canView(s.shipperId)).orElseThrow(ShipmentService::notFound);
		return changes.findByShipmentIdOrderByIdDesc(id).stream().map(MilestoneChangeResponse::from).toList();
	}

	/** 잠금을 잡은 뒤 읽어 잠금 순서와 기록 시각(latestEtaAsOf·이력) 순서를 맞춘다 */
	private static Instant now() {
		return Shipment.dbPrecision(Instant.now());
	}

	private Shipment lock(long id) {
		return shipments.findForUpdate(id).orElseThrow(ShipmentService::notFound);
	}

	/** api.md 7장. frontend/src/milestones.ts의 MilestoneChange와 1:1 */
	record MilestoneChangeResponse(long id, String subject, ChangeType changeType, Instant beforeAt, Instant afterAt,
			DelayReason reasonCode, String note, ChangeSource source, Long changedBy, Role changedByRole,
			Instant changedAt) {

		static MilestoneChangeResponse from(MilestoneChange c) {
			return new MilestoneChangeResponse(c.id, c.subject, c.changeType, c.beforeAt, c.afterAt, c.reasonCode,
					c.note, c.source, c.changedBy, c.changedByRole, c.changedAt);
		}

	}

}
