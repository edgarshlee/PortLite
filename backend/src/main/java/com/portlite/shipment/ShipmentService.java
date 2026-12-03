package com.portlite.shipment;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.portlite.common.BusinessException;
import com.portlite.identity.CurrentUser;
import com.portlite.identity.Role;
import com.portlite.outbox.Outbox;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@EnableConfigurationProperties(DelayProperties.class)
class ShipmentService {

	private final ShipmentRepository shipments;

	private final Outbox outbox;

	private final ApplicationEventPublisher events;

	private final Duration threshold;

	ShipmentService(ShipmentRepository shipments, Outbox outbox, ApplicationEventPublisher events,
			DelayProperties delay) {
		this.shipments = shipments;
		this.outbox = outbox;
		this.events = events;
		this.threshold = delay.delayThreshold();
	}

	// 선적 행과 마일스톤(지연 로딩)을 한 스냅샷에서 읽는다. READ COMMITTED면 사이에 커밋된 쓰기로 상태와 단계가 어긋난다
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	List<ShipmentResponse> list(CurrentUser user) {
		List<Shipment> found = user.isOperator() ? shipments.findAllByOrderByIdDesc()
				: shipments.findByShipperIdOrderByIdDesc(user.id());
		Instant now = Instant.now();
		return found.stream().map(s -> ShipmentResponse.from(s, now, threshold)).toList();
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	ShipmentResponse get(CurrentUser user, long id) {
		return shipments.findById(id)
			.filter(s -> user.canView(s.shipperId))
			.map(s -> ShipmentResponse.from(s, Instant.now(), threshold))
			.orElseThrow(ShipmentService::notFound);
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	ShipmentResponse cancel(long id) {
		Shipment shipment = shipments.findForUpdate(id).orElseThrow(ShipmentService::notFound);
		boolean cancelled = shipment.cancel();
		// 리스너의 벌크 삭제가 영속성 컨텍스트를 비우므로 응답(지연 로딩 마일스톤)을 먼저 만든다
		ShipmentResponse response = ShipmentResponse.from(shipment, Instant.now(), threshold);
		if (cancelled) {
			UUID messageId = UUID.randomUUID();
			outbox.append(messageId, ShipmentApi.BOOKING_REQUESTS_TOPIC, shipment.carrierBookingRef, Map.of(
					"messageId", messageId.toString(),
					"messageType", "SHIPMENT_CANCELLED",
					"schemaVersion", 1,
					"carrierBookingRef", shipment.carrierBookingRef));
			// 동기 리스너(order 모듈의 배정 해제)가 같은 트랜잭션에서 실행된다
			events.publishEvent(new ShipmentCancelled(shipment.id, shipment.bookingId));
		}
		return response;
	}

	static BusinessException notFound() {
		return new BusinessException(HttpStatus.NOT_FOUND, "SHIPMENT_NOT_FOUND", "선적을 찾을 수 없습니다.");
	}

	record ShipmentResponse(long id, String shipmentNo, long bookingId, String carrierBookingRef, String pol,
			String pod, LocalDate plannedEtd, Instant originalEta, Instant latestEta, ShipmentStatus status,
			boolean delayed, Instant createdAt, Instant docCutoffAt, Instant cargoCutoffAt,
			List<MilestoneResponse> milestones) {

		/** 단계 상태는 조회 시각 기준으로 계산한다(plan.md 4장) */
		static ShipmentResponse from(Shipment s, Instant now, Duration threshold) {
			List<ShipmentMilestone> ordered = List.copyOf(s.milestones.values());
			boolean active = s.status != ShipmentStatus.CANCELLED;
			List<MilestoneResponse> milestones = new ArrayList<>();
			for (int i = 0; i < ordered.size(); i++) {
				ShipmentMilestone m = ordered.get(i);
				boolean laterDone = ordered.subList(i + 1, ordered.size()).stream().anyMatch(l -> l.actualAt != null);
				milestones.add(new MilestoneResponse(m.code,
						MilestoneState.of(m.plannedAt, m.actualAt, laterDone, active, now, threshold),
						MilestoneState.late(m.originalPlannedAt, m.actualAt, threshold), m.originalPlannedAt,
						m.plannedAt, m.actualAt, s.editable(m), s.undoable(m), m.updatedSource, m.updatedBy,
						m.updatedByRole, m.updatedAt, m.reasonCode, m.note));
			}
			return new ShipmentResponse(s.id, s.shipmentNo, s.bookingId, s.carrierBookingRef, s.pol, s.pod,
					s.plannedEtd, s.originalEta, s.latestEta, s.status, s.delayed, s.createdAt, s.docCutoffAt,
					s.cargoCutoffAt, milestones);
		}

	}

	/** api.md 2장 마일스톤 필드. frontend/src/milestones.ts의 Milestone과 1:1 */
	record MilestoneResponse(MilestoneCode code, MilestoneState state, boolean late, Instant originalPlannedAt,
			Instant plannedAt, Instant actualAt, boolean editable, boolean undoable, ChangeSource updatedSource,
			Long updatedBy, Role updatedByRole, Instant updatedAt, DelayReason reasonCode, String note) {
	}

}
