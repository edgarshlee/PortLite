package com.portlite.booking;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import org.hibernate.annotations.Generated;

import com.portlite.common.BusinessException;

import org.springframework.http.HttpStatus;

/** 상태 전이 규칙은 docs/domain-model.md 4장. 승인·거절은 PENDING에서 한 번만 가능하다. */
@Entity
class Booking {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;

	/** DB 시퀀스로 발급(BK-000001) */
	@Generated
	@Column(insertable = false, updatable = false)
	String bookingNo;

	Long quoteId;

	Long shipperId;

	@Enumerated(EnumType.STRING)
	BookingStatus status;

	Long decidedBy;

	Instant decidedAt;

	String rejectReason;

	Instant createdAt;

	@Version
	long version;

	protected Booking() {
	}

	static Booking request(long quoteId, long shipperId, Instant now) {
		Booking booking = new Booking();
		booking.quoteId = quoteId;
		booking.shipperId = shipperId;
		booking.status = BookingStatus.PENDING;
		booking.createdAt = now;
		return booking;
	}

	void approve(long operatorId, Instant now) {
		requirePending();
		status = BookingStatus.APPROVED;
		decidedBy = operatorId;
		decidedAt = now;
	}

	void reject(long operatorId, String reason, Instant now) {
		requirePending();
		status = BookingStatus.REJECTED;
		rejectReason = reason;
		decidedBy = operatorId;
		decidedAt = now;
	}

	private void requirePending() {
		if (status != BookingStatus.PENDING) {
			throw new BusinessException(HttpStatus.CONFLICT, "BOOKING_ALREADY_DECIDED", "이미 처리된 부킹입니다: " + status);
		}
	}

}
