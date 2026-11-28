package com.portlite.order;

import com.portlite.booking.BookingRejected;
import com.portlite.shipment.ShipmentCancelled;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 부킹 거절·선적 취소 시 그 부킹의 배정을 지워 잔량을 돌려준다.
 * 동기 리스너라 발행한 트랜잭션 안에서 실행되고, 실패하면 거절·취소도 함께 롤백된다.
 */
@Component
class AllocationReleaser {

	private final PoAllocationRepository allocations;

	AllocationReleaser(PoAllocationRepository allocations) {
		this.allocations = allocations;
	}

	@EventListener
	void on(BookingRejected event) {
		allocations.deleteByBookingId(event.bookingId());
	}

	@EventListener
	void on(ShipmentCancelled event) {
		allocations.deleteByBookingId(event.bookingId());
	}

}
