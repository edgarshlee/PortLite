package com.portlite.shipment;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.portlite.common.BusinessException;
import com.portlite.identity.CurrentUser;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ShipmentController {

	private final ShipmentRepository shipments;

	ShipmentController(ShipmentRepository shipments) {
		this.shipments = shipments;
	}

	// shortcut: 페이지 없이 전체를 반환, 데이터가 많아지면 Pageable 적용
	@GetMapping("/api/shipments")
	@Transactional(readOnly = true)
	List<ShipmentResponse> list(@AuthenticationPrincipal Jwt jwt) {
		CurrentUser user = CurrentUser.from(jwt);
		List<Shipment> found = user.isOperator() ? shipments.findAllByOrderByIdDesc()
				: shipments.findByShipperIdOrderByIdDesc(user.id());
		return found.stream().map(ShipmentResponse::from).toList();
	}

	@GetMapping("/api/shipments/{id}")
	@Transactional(readOnly = true)
	ShipmentResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		CurrentUser user = CurrentUser.from(jwt);
		return shipments.findById(id)
			.filter(s -> user.canView(s.shipperId))
			.map(ShipmentResponse::from)
			.orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "SHIPMENT_NOT_FOUND", "선적을 찾을 수 없습니다."));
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
