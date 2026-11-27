package com.portlite.shipment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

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
import com.portlite.shipment.ShipmentApi.NewShipment;

import org.springframework.http.HttpStatus;

/** 선적 애그리거트. 상태 전이 규칙은 docs/domain-model.md 5장(선사 이벤트 전이는 M3). */
@Entity
class Shipment {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;

	/** DB 시퀀스로 발급(SH-000001) */
	@Generated
	@Column(insertable = false, updatable = false)
	String shipmentNo;

	Long bookingId;

	Long shipperId;

	/** 승인 시 발급하는 선사 참조 키(PLC0000001), Kafka 파티션 키. ADR-0002 */
	@Generated
	@Column(insertable = false, updatable = false)
	String carrierBookingRef;

	String pol;

	String pod;

	LocalDate plannedEtd;

	/** 지연 판정의 기준. 바뀌지 않는다. */
	Instant originalEta;

	Instant latestEta;

	Instant latestEtaAsOf;

	@Enumerated(EnumType.STRING)
	ShipmentStatus status;

	boolean delayed;

	BigDecimal lastLatitude;

	BigDecimal lastLongitude;

	Instant positionAsOf;

	Instant createdAt;

	@Version
	long version;

	protected Shipment() {
	}

	static Shipment book(NewShipment command, Instant now) {
		Shipment shipment = new Shipment();
		shipment.bookingId = command.bookingId();
		shipment.shipperId = command.shipperId();
		shipment.pol = command.pol();
		shipment.pod = command.pod();
		shipment.plannedEtd = command.plannedEtd();
		shipment.originalEta = originalEta(command.plannedEtd(), command.transitDays());
		shipment.latestEta = shipment.originalEta;
		shipment.status = ShipmentStatus.BOOKED;
		shipment.createdAt = now;
		return shipment;
	}

	boolean cancel() {
		if (status == ShipmentStatus.CANCELLED) {
			return false;
		}
		if (status != ShipmentStatus.BOOKED) {
			throw new BusinessException(HttpStatus.CONFLICT, "SHIPMENT_NOT_CANCELLABLE", "출항 전 선적만 취소할 수 있습니다.");
		}
		status = ShipmentStatus.CANCELLED;
		delayed = false;
		return true;
	}

	/** 출항 예정일 00:00 UTC + 운송일수 */
	static Instant originalEta(LocalDate plannedEtd, int transitDays) {
		return plannedEtd.plusDays(transitDays).atStartOfDay(ZoneOffset.UTC).toInstant();
	}

}
