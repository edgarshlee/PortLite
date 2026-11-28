package com.portlite.order;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.portlite.identity.CurrentUser;
import com.portlite.order.PurchaseOrderService.PurchaseOrderResponse;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** API 명세: docs/po-booking-shipment/api.md */
@RestController
class PurchaseOrderController {

	private final PurchaseOrderService orders;

	PurchaseOrderController(PurchaseOrderService orders) {
		this.orders = orders;
	}

	@PostMapping("/api/purchase-orders")
	@PreAuthorize("hasRole('SHIPPER')")
	@ResponseStatus(HttpStatus.CREATED)
	PurchaseOrderResponse register(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody NewPurchaseOrder request) {
		return orders.register(CurrentUser.from(jwt), request);
	}

	@GetMapping("/api/purchase-orders")
	List<PurchaseOrderResponse> list(@AuthenticationPrincipal Jwt jwt,
			@RequestParam(required = false) PurchaseOrderStatus status) {
		return orders.list(CurrentUser.from(jwt), status);
	}

	@GetMapping("/api/purchase-orders/{id}")
	PurchaseOrderResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		return orders.get(CurrentUser.from(jwt), id);
	}

	@PostMapping("/api/purchase-orders/{id}/cargo-ready")
	@PreAuthorize("hasRole('SHIPPER')")
	PurchaseOrderResponse cargoReady(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
			@Valid @RequestBody CargoReadyRequest request) {
		return orders.markCargoReady(CurrentUser.from(jwt), id, request.cargoReadyDate());
	}

	@PostMapping("/api/purchase-orders/{id}/cancel")
	@PreAuthorize("hasRole('SHIPPER')")
	PurchaseOrderResponse cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		return orders.cancel(CurrentUser.from(jwt), id);
	}

	record NewPurchaseOrder(@NotBlank @Size(max = 30) String poNumber, @NotBlank @Size(max = 100) String supplierName,
			@NotNull @Size(min = 1, max = 50) List<@Valid @NotNull NewLine> lines) {
	}

	record NewLine(@NotBlank @Size(max = 40) String sku, @NotBlank @Size(max = 200) String description,
			@Min(1) @Max(1_000_000) int quantity) {
	}

	record CargoReadyRequest(@NotNull LocalDate cargoReadyDate) {
	}

}
