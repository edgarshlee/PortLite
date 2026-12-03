package com.portlite.shipment;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKey;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Version;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.SortNatural;

import com.portlite.common.BusinessException;
import com.portlite.shipment.MilestoneChange.ChangeType;
import com.portlite.shipment.ShipmentApi.NewShipment;

import org.springframework.http.HttpStatus;

/**
 * 선적 애그리거트. 상태 전이 규칙은 docs/domain-model.md 5장.
 * 마일스톤 규칙(검증·상태 동기화·이력)은 docs/milestone-tracking/plan.md 3·4·7장.
 */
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

	Instant docCutoffAt;

	Instant cargoCutoffAt;

	/** 6단계 고정. 키 순서 = 단계 순서 */
	@OneToMany(cascade = CascadeType.PERSIST)
	@JoinColumn(name = "shipment_id", nullable = false, updatable = false)
	@MapKey(name = "code")
	@SortNatural
	SortedMap<MilestoneCode, ShipmentMilestone> milestones = new TreeMap<>();

	/** 추가만 한다. 조회는 MilestoneChangeRepository */
	@OneToMany(cascade = CascadeType.PERSIST)
	@JoinColumn(name = "shipment_id", nullable = false, updatable = false)
	List<MilestoneChange> changes = new ArrayList<>();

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
		for (MilestoneCode code : MilestoneCode.values()) {
			shipment.milestones.put(code, new ShipmentMilestone(code));
		}
		shipment.systemPlan(MilestoneCode.BOOKING_CONFIRMED, now, now);
		shipment.systemPlan(MilestoneCode.DEPARTURE, startOfDay(command.plannedEtd()), now);
		shipment.systemPlan(MilestoneCode.ARRIVAL, shipment.originalEta, now);
		return shipment;
	}

	/** 선적 생성 시 처음 계획. 부킹 승인은 그 자리에서 완료된다 */
	private void systemPlan(MilestoneCode code, Instant at, Instant now) {
		ShipmentMilestone m = milestones.get(code);
		m.originalPlannedAt = at;
		m.plannedAt = at;
		m.touch(Actor.SYSTEM, now, null, null);
		if (code == MilestoneCode.BOOKING_CONFIRMED) {
			m.actualAt = at;
			changes.add(new MilestoneChange(code.name(), ChangeType.ACTUAL, null, at, null, null, Actor.SYSTEM, now));
		}
		else {
			changes.add(new MilestoneChange(code.name(), ChangeType.PLAN, null, at, null, null, Actor.SYSTEM, now));
		}
	}

	/** 예정일 입력·변경. 늦추면 사유 필수 */
	void plan(MilestoneCode code, Instant at, DelayReason reason, String note, Actor actor, Instant now,
			Duration threshold) {
		at = dbPrecision(at);
		ShipmentMilestone m = editableMilestone(code);
		if (m.actualAt != null) {
			throw new BusinessException(HttpStatus.CONFLICT, "MILESTONE_ALREADY_DONE",
					"완료된 단계의 예정일은 바꿀 수 없습니다: %s %s".formatted(shipmentNo, code));
		}
		if (at.equals(m.plannedAt)) {
			return;
		}
		boolean postponed = m.plannedAt != null && at.isAfter(m.plannedAt);
		checkReason(postponed && actor.source() != ChangeSource.CARRIER, reason, note, "예정일을 늦추려면 지연 사유가 필요합니다: %s %s (%s → %s)"
			.formatted(shipmentNo, code, m.plannedAt, at));
		Instant before = m.plannedAt;
		m.plannedAt = at;
		if (m.originalPlannedAt == null) {
			m.originalPlannedAt = at;
		}
		m.touch(actor, now, reason, note);
		if (code == MilestoneCode.ARRIVAL) {
			latestEta = at;
			latestEtaAsOf = now;
		}
		sync(threshold);
		changes.add(new MilestoneChange(code.name(), ChangeType.PLAN, before, at, reason, note, actor, now));
	}

	/** 실제일 기록·정정. 순서는 강제하지 않는다. 기준선 + 기준값을 넘으면 사유 필수 */
	void recordActual(MilestoneCode code, Instant at, DelayReason reason, String note, Actor actor, Instant now,
			Duration threshold) {
		at = dbPrecision(at);
		ShipmentMilestone m = editableMilestone(code);
		if (at.equals(m.actualAt)) {
			return;
		}
		if (at.isAfter(now)) {
			throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "ACTUAL_IN_FUTURE",
					"실제일은 미래일 수 없습니다: %s %s (%s)".formatted(shipmentNo, code, at));
		}
		checkReason(MilestoneState.late(m.originalPlannedAt, at, threshold) && actor.source() != ChangeSource.CARRIER, reason, note,
				"처음 예정보다 늦게 완료했으면 지연 사유가 필요합니다: %s %s (예정 %s, 실제 %s)"
					.formatted(shipmentNo, code, m.originalPlannedAt, at));
		Instant before = m.actualAt;
		m.actualAt = at;
		m.touch(actor, now, reason, note);
		sync(threshold);
		changes.add(new MilestoneChange(code.name(), ChangeType.ACTUAL, before, at, reason, note, actor, now));
	}

	/** 실제일 되돌리기. 가장 뒤 완료 단계이고 사람이 넣은 기록만 */
	void undoActual(MilestoneCode code, String note, Actor actor, Instant now, Duration threshold) {
		ensureActive();
		ShipmentMilestone m = milestones.get(code);
		if (!undoable(m)) {
			throw new BusinessException(HttpStatus.CONFLICT, "MILESTONE_UNDO_NOT_ALLOWED",
					"되돌릴 수 없습니다: %s %s (%s)".formatted(shipmentNo, code, whyNotUndoable(m)));
		}
		Instant before = m.actualAt;
		m.actualAt = null;
		m.touch(actor, now, null, note);
		sync(threshold);
		changes.add(new MilestoneChange(code.name(), ChangeType.UNDO, before, null, null, note, actor, now));
	}

	/** 서류·반입 마감 전체 교체. null이면 지운다 */
	void changeCutoffs(Instant doc, Instant cargo, Actor actor, Instant now) {
		doc = dbPrecision(doc);
		cargo = dbPrecision(cargo);
		ensureActive();
		if (!Objects.equals(docCutoffAt, doc)) {
			changes.add(new MilestoneChange("DOC_CUTOFF", ChangeType.PLAN, docCutoffAt, doc, null, null, actor, now));
			docCutoffAt = doc;
		}
		if (!Objects.equals(cargoCutoffAt, cargo)) {
			changes.add(new MilestoneChange("CARGO_CUTOFF", ChangeType.PLAN, cargoCutoffAt, cargo, null, null, actor, now));
			cargoCutoffAt = cargo;
		}
	}

	boolean editable(ShipmentMilestone m) {
		return status != ShipmentStatus.CANCELLED && m.code != MilestoneCode.BOOKING_CONFIRMED;
	}

	boolean undoable(ShipmentMilestone m) {
		return whyNotUndoable(m) == null;
	}

	private String whyNotUndoable(ShipmentMilestone m) {
		if (status == ShipmentStatus.CANCELLED) {
			return "취소된 선적";
		}
		if (m.actualAt == null) {
			return "실제일 없음";
		}
		if (milestones.tailMap(m.code).values().stream().anyMatch(later -> later != m && later.actualAt != null)) {
			return "뒤 단계에 실제일이 있음";
		}
		if (m.updatedSource != ChangeSource.MANUAL) {
			return "운영자가 입력한 기록이 아님(" + m.updatedSource + ")";
		}
		return null;
	}

	private ShipmentMilestone editableMilestone(MilestoneCode code) {
		ensureActive();
		ShipmentMilestone m = milestones.get(code);
		if (!editable(m)) {
			throw new BusinessException(HttpStatus.CONFLICT, "MILESTONE_NOT_EDITABLE",
					"부킹 승인 단계는 시스템 기록이라 바꿀 수 없습니다: " + shipmentNo);
		}
		return m;
	}

	private void ensureActive() {
		if (status == ShipmentStatus.CANCELLED) {
			throw new BusinessException(HttpStatus.CONFLICT, "SHIPMENT_CANCELLED", "취소된 선적입니다: " + shipmentNo);
		}
	}

	/** PostgreSQL timestamptz는 마이크로초까지 저장한다. 같은 값 재전송(멱등) 비교가 저장 전후로 같도록 먼저 자른다 */
	static Instant dbPrecision(Instant at) {
		return at == null ? null : at.truncatedTo(ChronoUnit.MICROS);
	}

	/** 사람 입력만 사유를 요구한다. 선사 값(M3)은 사유 없이 올 수 있다(plan.md 10장) */
	private static void checkReason(boolean required, DelayReason reason, String note, String detail) {
		if (required && reason == null) {
			throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "DELAY_REASON_REQUIRED", detail);
		}
		if (reason == DelayReason.OTHER && (note == null || note.isBlank())) {
			throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "DELAY_REASON_REQUIRED",
					"사유가 기타(OTHER)면 메모가 필요합니다.");
		}
	}

	/** 출항·도착 실제일 → 상태, 도착 예정 → ETA 지연(plan.md 3·4장) */
	private void sync(Duration threshold) {
		ShipmentMilestone arrival = milestones.get(MilestoneCode.ARRIVAL);
		status = arrival.actualAt != null ? ShipmentStatus.ARRIVED
				: milestones.get(MilestoneCode.DEPARTURE).actualAt != null ? ShipmentStatus.DEPARTED
						: ShipmentStatus.BOOKED;
		delayed = status != ShipmentStatus.ARRIVED
				&& arrival.plannedAt.isAfter(arrival.originalPlannedAt.plus(threshold));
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
		return startOfDay(plannedEtd.plusDays(transitDays));
	}

	private static Instant startOfDay(LocalDate date) {
		return date.atStartOfDay(ZoneOffset.UTC).toInstant();
	}

}
