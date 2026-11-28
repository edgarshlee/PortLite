package com.portlite.booking;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 다른 모듈(order)이 쓰는 부킹 공개 API. */
@Service
public class BookingApi {

	private final BookingRepository bookings;

	BookingApi(BookingRepository bookings) {
		this.bookings = bookings;
	}

	/**
	 * 부킹 행을 잠그고 돌려준다. 잠금은 호출자 트랜잭션이 끝날 때까지 유지되어
	 * 같은 부킹의 승인·거절과 배정 변경을 순서대로 처리하게 한다.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<BookingRef> lockForAllocation(long bookingId) {
		return bookings.findForUpdate(bookingId).map(BookingRef::from);
	}

	@Transactional(readOnly = true)
	public Map<Long, BookingRef> findByIds(Collection<Long> bookingIds) {
		return bookings.findAllById(bookingIds).stream().collect(Collectors.toMap(b -> b.id, BookingRef::from));
	}

	public record BookingRef(long id, String bookingNo, long shipperId, BookingStatus status) {

		static BookingRef from(Booking b) {
			return new BookingRef(b.id, b.bookingNo, b.shipperId, b.status);
		}

	}

}
