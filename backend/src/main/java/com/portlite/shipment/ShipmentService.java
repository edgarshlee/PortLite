package com.portlite.shipment;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.portlite.common.BusinessException;
import com.portlite.identity.CurrentUser;
import com.portlite.outbox.Outbox;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ShipmentService {

	private final ShipmentRepository shipments;

	private final Outbox outbox;

	private final ApplicationEventPublisher events;

	ShipmentService(ShipmentRepository shipments, Outbox outbox, ApplicationEventPublisher events) {
		this.shipments = shipments;
		this.outbox = outbox;
		this.events = events;
	}

	@Transactional(readOnly = true)
	List<ShipmentResponse> list(CurrentUser user) {
		List<Shipment> found = user.isOperator() ? shipments.findAllByOrderByIdDesc()
				: shipments.findByShipperIdOrderByIdDesc(user.id());
		return found.stream().map(ShipmentResponse::from).toList();
	}

	@Transactional(readOnly = true)
	ShipmentResponse get(CurrentUser user, long id) {
		return shipments.findById(id)
			.filter(s -> user.canView(s.shipperId))
			.map(ShipmentResponse::from)
			.orElseThrow(ShipmentService::notFound);
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	ShipmentResponse cancel(long id) {
		Shipment shipment = shipments.findForUpdate(id).orElseThrow(ShipmentService::notFound);
		if (shipment.cancel()) {
			UUID messageId = UUID.randomUUID();
			outbox.append(messageId, ShipmentApi.BOOKING_REQUESTS_TOPIC, shipment.carrierBookingRef, Map.of(
					"messageId", messageId.toString(),
					"messageType", "SHIPMENT_CANCELLED",
					"schemaVersion", 1,
					"carrierBookingRef", shipment.carrierBookingRef));
			// 동기 리스너(order 모듈의 배정 해제)가 같은 트랜잭션에서 실행된다
			events.publishEvent(new ShipmentCancelled(shipment.id, shipment.bookingId));
		}
		return ShipmentResponse.from(shipment);
	}

	private static BusinessException notFound() {
		return new BusinessException(HttpStatus.NOT_FOUND, "SHIPMENT_NOT_FOUND", "선적을 찾을 수 없습니다.");
	}

	record ShipmentResponse(long id, String shipmentNo, long bookingId, String carrierBookingRef, String pol,
			String pod, LocalDate plannedEtd, Instant originalEta, Instant latestEta, ShipmentStatus status,
			boolean delayed, Instant createdAt) {

		static ShipmentResponse from(Shipment s) {
			return new ShipmentResponse(s.id, s.shipmentNo, s.bookingId, s.carrierBookingRef, s.pol, s.pod,
					s.plannedEtd, s.originalEta, s.latestEta, s.status, s.delayed, s.createdAt);
		}

	}

}
