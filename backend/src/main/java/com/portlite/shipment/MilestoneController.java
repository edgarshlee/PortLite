package com.portlite.shipment;

import java.time.Instant;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.portlite.identity.CurrentUser;
import com.portlite.shipment.MilestoneService.MilestoneChangeResponse;
import com.portlite.shipment.ShipmentService.ShipmentResponse;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** docs/milestone-tracking/api.md 3~7장 */
@RestController
class MilestoneController {

	private final MilestoneService milestones;

	MilestoneController(MilestoneService milestones) {
		this.milestones = milestones;
	}

	@PostMapping("/api/shipments/{id}/milestones/{code}/plan")
	ShipmentResponse plan(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @PathVariable MilestoneCode code,
			@Valid @RequestBody PlanRequest request) {
		return milestones.plan(CurrentUser.from(jwt), id, code, request.plannedAt(), request.reasonCode(),
				request.note());
	}

	@PostMapping("/api/shipments/{id}/milestones/{code}/actual")
	ShipmentResponse actual(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @PathVariable MilestoneCode code,
			@Valid @RequestBody ActualRequest request) {
		return milestones.recordActual(CurrentUser.from(jwt), id, code, request.actualAt(), request.reasonCode(),
				request.note());
	}

	@PostMapping("/api/shipments/{id}/milestones/{code}/undo")
	ShipmentResponse undo(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @PathVariable MilestoneCode code,
			@Valid @RequestBody UndoRequest request) {
		return milestones.undo(CurrentUser.from(jwt), id, code, request.note());
	}

	@PutMapping("/api/shipments/{id}/cutoffs")
	ShipmentResponse cutoffs(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
			@RequestBody CutoffsRequest request) {
		return milestones.changeCutoffs(CurrentUser.from(jwt), id, request.docCutoffAt(), request.cargoCutoffAt());
	}

	@GetMapping("/api/shipments/{id}/milestone-changes")
	List<MilestoneChangeResponse> changes(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		return milestones.changes(CurrentUser.from(jwt), id);
	}

	record PlanRequest(@NotNull Instant plannedAt, DelayReason reasonCode, @Size(max = 500) String note) {
	}

	record ActualRequest(@NotNull Instant actualAt, DelayReason reasonCode, @Size(max = 500) String note) {
	}

	record UndoRequest(@NotBlank @Size(max = 500) String note) {
	}

	record CutoffsRequest(Instant docCutoffAt, Instant cargoCutoffAt) {
	}

}
