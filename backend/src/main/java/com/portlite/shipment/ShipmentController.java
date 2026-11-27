package com.portlite.shipment;

import java.util.List;

import com.portlite.identity.CurrentUser;
import com.portlite.shipment.ShipmentService.ShipmentResponse;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ShipmentController {

	private final ShipmentService shipments;

	ShipmentController(ShipmentService shipments) {
		this.shipments = shipments;
	}

	@GetMapping("/api/shipments")
	List<ShipmentResponse> list(@AuthenticationPrincipal Jwt jwt) {
		return shipments.list(CurrentUser.from(jwt));
	}

	@GetMapping("/api/shipments/{id}")
	ShipmentResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		return shipments.get(CurrentUser.from(jwt), id);
	}

	@PostMapping("/api/shipments/{id}/cancel")
	ShipmentResponse cancel(@PathVariable long id) {
		return shipments.cancel(id);
	}

}
