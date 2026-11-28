package com.portlite.order;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.portlite.identity.CurrentUser;
import com.portlite.order.AllocationService.BookingAllocations;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** URL은 부킹 하위지만 배정은 order 모듈이 담당한다(booking은 order를 모른다). */
@RestController
class AllocationController {

	private final AllocationService allocations;

	AllocationController(AllocationService allocations) {
		this.allocations = allocations;
	}

	@GetMapping("/api/bookings/{id}/allocations")
	BookingAllocations get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		return allocations.get(CurrentUser.from(jwt), id);
	}

	/** 화주는 본인 부킹, 운영자는 전체. 권한 차이는 서비스의 소유권 검사 하나다. */
	@PutMapping("/api/bookings/{id}/allocations")
	BookingAllocations replace(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
			@Valid @RequestBody AllocationRequest request) {
		return allocations.replace(CurrentUser.from(jwt), id, request.lines());
	}

	record AllocationRequest(@NotNull @Size(max = 200) List<@Valid @NotNull LineQuantity> lines) {
	}

	record LineQuantity(@NotNull Long poLineId, @Min(1) int quantity) {
	}

}
