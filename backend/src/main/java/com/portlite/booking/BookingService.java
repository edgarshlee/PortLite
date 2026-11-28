package com.portlite.booking;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.portlite.common.BusinessException;
import com.portlite.identity.CurrentUser;
import com.portlite.quote.QuoteApi;
import com.portlite.quote.QuoteApi.QuoteSnapshot;
import com.portlite.quote.TransportMode;
import com.portlite.shipment.ShipmentApi;
import com.portlite.shipment.ShipmentApi.CargoContainer;
import com.portlite.shipment.ShipmentApi.NewShipment;
import com.portlite.shipment.ShipmentApi.ShipmentRef;
import org.hibernate.exception.ConstraintViolationException;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class BookingService {

	private final BookingRepository bookings;

	private final QuoteApi quoteApi;

	private final ShipmentApi shipmentApi;

	private final TransactionTemplate tx;

	private final ApplicationEventPublisher events;

	BookingService(BookingRepository bookings, QuoteApi quoteApi, ShipmentApi shipmentApi,
			PlatformTransactionManager transactionManager, ApplicationEventPublisher events) {
		this.events = events;
		this.bookings = bookings;
		this.quoteApi = quoteApi;
		this.shipmentApi = shipmentApi;
		this.tx = new TransactionTemplate(transactionManager);
	}

	/** 견적을 수락해 부킹을 만든다. 이미 수락한 견적이면 기존 부킹을 돌려준다(created=false). */
	Requested request(CurrentUser shipper, long quoteId) {
		return retryOnConflict(() -> {
			var existing = bookings.findByQuoteId(quoteId);
			if (existing.isPresent()) {
				if (existing.get().shipperId != shipper.id()) {
					throw new BusinessException(HttpStatus.NOT_FOUND, "QUOTE_NOT_FOUND", "견적을 찾을 수 없습니다.");
				}
				return new Requested(toResponse(existing.get()), false);
			}
			QuoteSnapshot quote = quoteApi.accept(shipper, quoteId);
			// 즉시 flush해 quote_id 유일 제약 위반(동시 수락)을 이 트랜잭션 안에서 드러낸다
			Booking booking = bookings.saveAndFlush(Booking.request(quote.id(), quote.shipperId(), Instant.now()));
			return new Requested(toResponse(booking), true);
		});
	}

	/** 승인과 선적 생성·Outbox 기록을 한 트랜잭션으로 처리한다. 이미 승인된 부킹이면 기존 결과를 돌려준다. */
	BookingResponse approve(CurrentUser operator, long bookingId) {
		return retryOnConflict(() -> {
			Booking booking = load(bookingId);
			if (booking.status == BookingStatus.APPROVED) {
				return toResponse(booking);
			}
			booking.approve(operator.id(), Instant.now());
			QuoteSnapshot quote = quoteApi.snapshot(booking.quoteId);
			shipmentApi.createFor(new NewShipment(booking.id, booking.shipperId, quote.pol(), quote.pod(), quote.etd(),
					quote.transitDays(), quote.mode().name(),
					quote.containers().stream().map(c -> new CargoContainer(c.containerType(), c.quantity())).toList(),
					quote.cbm(), quote.weightKg()));
			return toResponse(booking);
		});
	}

	BookingResponse reject(CurrentUser operator, long bookingId, String reason) {
		return retryOnConflict(() -> {
			Booking booking = load(bookingId);
			booking.reject(operator.id(), reason, Instant.now());
			// 동기 리스너(order 모듈의 배정 해제)가 같은 트랜잭션에서 실행된다
			events.publishEvent(new BookingRejected(booking.id));
			return toResponse(booking);
		});
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	BookingResponse get(CurrentUser user, long bookingId) {
		return bookings.findById(bookingId)
			.filter(b -> user.canView(b.shipperId))
			.map(this::toResponse)
			.orElseThrow(BookingService::notFound);
	}

	// shortcut: 페이지 없이 전체를 반환, 데이터가 많아지면 Pageable 적용
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	List<BookingResponse> list(CurrentUser user, BookingStatus status) {
		List<Booking> found;
		if (user.isOperator()) {
			found = status == null ? bookings.findAllByOrderByIdDesc() : bookings.findByStatusOrderByIdDesc(status);
		}
		else {
			found = bookings.findByShipperIdOrderByIdDesc(user.id()).stream()
				.filter(b -> status == null || b.status == status)
				.toList();
		}
		Map<Long, QuoteSnapshot> quotes = quoteApi.snapshots(found.stream().map(b -> b.quoteId).toList());
		Map<Long, ShipmentRef> shipments = shipmentApi.findByBookingIds(found.stream().map(b -> b.id).toList());
		return found.stream().map(b -> BookingResponse.from(b, quotes.get(b.quoteId), shipments.get(b.id))).toList();
	}

	/**
	 * 동시 요청에 진 트랜잭션(낙관적 락 충돌, 유일 제약 위반)은 롤백하고, 새 트랜잭션에서 최신 상태로 다시 판정한다.
	 * 이긴 쪽이 이미 커밋했으므로 두 번째 시도는 "이미 처리됨" 경로를 탄다.
	 */
	private <T> T retryOnConflict(Supplier<T> action) {
		try {
			return tx.execute(status -> action.get());
		}
		catch (OptimisticLockingFailureException conflict) {
			return tx.execute(status -> action.get());
		}
		catch (DataIntegrityViolationException failure) {
			if (!isBookingConflict(failure)) {
				throw failure;
			}
			return tx.execute(status -> action.get());
		}
	}

	private static boolean isBookingConflict(DataIntegrityViolationException failure) {
		for (Throwable cause = failure.getCause(); cause != null; cause = cause.getCause()) {
			if (cause instanceof ConstraintViolationException violation) {
				String constraint = violation.getConstraintName();
				return "booking_quote_id_key".equals(constraint) || "shipment_booking_id_key".equals(constraint);
			}
		}
		return false;
	}

	private Booking load(long bookingId) {
		return bookings.findById(bookingId).orElseThrow(BookingService::notFound);
	}

	private BookingResponse toResponse(Booking booking) {
		ShipmentRef shipment = booking.status == BookingStatus.APPROVED
				? shipmentApi.findByBookingId(booking.id).orElse(null) : null;
		return BookingResponse.from(booking, quoteApi.snapshot(booking.quoteId), shipment);
	}

	private static BusinessException notFound() {
		return new BusinessException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "부킹을 찾을 수 없습니다.");
	}

	record Requested(BookingResponse booking, boolean created) {
	}

	record BookingResponse(long id, String bookingNo, BookingStatus status, long quoteId, long shipperId,
			String pol, String pod, TransportMode mode, LocalDate etd, Instant createdAt, Instant decidedAt,
			String rejectReason, ShipmentRef shipment) {

		static BookingResponse from(Booking b, QuoteSnapshot quote, ShipmentRef shipment) {
			return new BookingResponse(b.id, b.bookingNo, b.status, b.quoteId, b.shipperId, quote.pol(), quote.pod(),
					quote.mode(), quote.etd(), b.createdAt, b.decidedAt, b.rejectReason, shipment);
		}

	}

}
