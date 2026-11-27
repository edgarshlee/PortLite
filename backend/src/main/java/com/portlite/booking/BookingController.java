package com.portlite.booking;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.portlite.booking.BookingService.BookingResponse;
import com.portlite.booking.BookingService.Requested;
import com.portlite.identity.CurrentUser;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class BookingController {

	private final BookingService bookings;

	BookingController(BookingService bookings) {
		this.bookings = bookings;
	}

	/** 견적 수락. 새로 만들면 201, 이미 수락한 견적이면 기존 부킹과 200. */
	@PostMapping("/api/bookings")
	@PreAuthorize("hasRole('SHIPPER')")
	ResponseEntity<BookingResponse> request(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BookingRequest request) {
		Requested result = bookings.request(CurrentUser.from(jwt), request.quoteId());
		return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.booking());
	}

	@GetMapping("/api/bookings")
	List<BookingResponse> list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) BookingStatus status) {
		return bookings.list(CurrentUser.from(jwt), status);
	}

	@GetMapping("/api/bookings/{id}")
	BookingResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		return bookings.get(CurrentUser.from(jwt), id);
	}

	@PostMapping("/api/bookings/{id}/approve")
	@PreAuthorize("hasRole('OPERATOR')")
	BookingResponse approve(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		return bookings.approve(CurrentUser.from(jwt), id);
	}

	@PostMapping("/api/bookings/{id}/reject")
	@PreAuthorize("hasRole('OPERATOR')")
	BookingResponse reject(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
			@Valid @RequestBody RejectRequest request) {
		return bookings.reject(CurrentUser.from(jwt), id, request.reason().trim());
	}

	record BookingRequest(@NotNull Long quoteId) {
	}

	record RejectRequest(@NotBlank @Size(max = 500) String reason) {
	}

}
