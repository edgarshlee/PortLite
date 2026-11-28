package com.portlite.shipment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import com.portlite.outbox.Outbox;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 다른 모듈(booking)이 쓰는 선적 공개 API. */
@Service
public class ShipmentApi {

	static final String BOOKING_REQUESTS_TOPIC = "carrier.booking.requests";

	private final ShipmentRepository shipments;

	private final Outbox outbox;

	ShipmentApi(ShipmentRepository shipments, Outbox outbox) {
		this.shipments = shipments;
		this.outbox = outbox;
	}

	/**
	 * 승인된 부킹의 선적을 만들고 선사 전달 메시지를 Outbox에 기록한다.
	 * 부킹 승인과 한 트랜잭션이어야 하므로 진행 중인 트랜잭션에서만 호출할 수 있다.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public ShipmentRef createFor(NewShipment command) {
		// 즉시 flush해 booking_id 유일 제약 위반(동시 승인)을 이 시점에 드러낸다
		Shipment shipment = shipments.saveAndFlush(Shipment.book(command, Instant.now()));
		UUID messageId = UUID.randomUUID();
		outbox.append(messageId, BOOKING_REQUESTS_TOPIC, shipment.carrierBookingRef,
				bookedMessage(messageId, shipment, command));
		return ShipmentRef.from(shipment);
	}

	/** 부킹의 선적 행을 잠그고 돌려준다. 같은 선적의 취소와 배정 변경을 순서대로 처리하게 한다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<ShipmentRef> lockByBookingId(long bookingId) {
		return shipments.findByBookingIdForUpdate(bookingId).map(ShipmentRef::from);
	}

	@Transactional(readOnly = true)
	public Optional<ShipmentRef> findByBookingId(long bookingId) {
		return shipments.findByBookingId(bookingId).map(ShipmentRef::from);
	}

	@Transactional(readOnly = true)
	public Map<Long, ShipmentRef> findByBookingIds(Collection<Long> bookingIds) {
		return shipments.findByBookingIdIn(bookingIds).stream()
			.collect(Collectors.toMap(s -> s.bookingId, ShipmentRef::from));
	}

	/** docs/event-contracts.md 2장 SHIPMENT_BOOKED */
	private static Map<String, Object> bookedMessage(UUID messageId, Shipment s, NewShipment command) {
		Map<String, Object> message = new LinkedHashMap<>();
		message.put("messageId", messageId.toString());
		message.put("messageType", "SHIPMENT_BOOKED");
		message.put("schemaVersion", 1);
		message.put("carrierBookingRef", s.carrierBookingRef);
		message.put("pol", s.pol);
		message.put("pod", s.pod);
		message.put("plannedEtd", s.plannedEtd.toString());
		message.put("originalEta", s.originalEta.toString());
		message.put("mode", command.mode());
		message.put("containers", command.containers());
		message.put("cbm", command.cbm());
		message.put("weightKg", command.weightKg());
		return message;
	}

	public record NewShipment(long bookingId, long shipperId, String pol, String pod, LocalDate plannedEtd,
			int transitDays, String mode, List<CargoContainer> containers, BigDecimal cbm, BigDecimal weightKg) {
	}

	public record CargoContainer(String containerType, int quantity) {
	}

	public record ShipmentRef(long id, String shipmentNo, String carrierBookingRef, ShipmentStatus status) {

		static ShipmentRef from(Shipment s) {
			return new ShipmentRef(s.id, s.shipmentNo, s.carrierBookingRef, s.status);
		}

	}

}
