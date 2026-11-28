package com.portlite.order;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Version;

import com.portlite.common.BusinessException;

import org.springframework.http.HttpStatus;

/** 발주. 상태 전이 규칙은 docs/po-booking-shipment/plan.md 3장. */
@Entity
class PurchaseOrder {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;

	String poNumber;

	Long shipperId;

	String supplierName;

	@Enumerated(EnumType.STRING)
	PurchaseOrderStatus status;

	LocalDate cargoReadyDate;

	Instant createdAt;

	@Version
	long version;

	@OneToMany(cascade = CascadeType.PERSIST)
	@JoinColumn(name = "po_id", nullable = false, updatable = false)
	@OrderBy("lineNo")
	List<PoLine> lines = new ArrayList<>();

	protected PurchaseOrder() {
	}

	static PurchaseOrder register(long shipperId, String poNumber, String supplierName, List<PoLine> lines,
			Instant now) {
		PurchaseOrder po = new PurchaseOrder();
		po.shipperId = shipperId;
		po.poNumber = poNumber;
		po.supplierName = supplierName;
		po.status = PurchaseOrderStatus.OPEN;
		po.createdAt = now;
		po.lines.addAll(lines);
		return po;
	}

	/** 처음 확정이면 CARGO_READY로, 이미 확정됐으면 날짜만 바꾼다. */
	void markCargoReady(LocalDate date) {
		if (status == PurchaseOrderStatus.CANCELLED) {
			throw new BusinessException(HttpStatus.CONFLICT, "PO_CANCELLED", "취소된 발주입니다: " + poNumber);
		}
		status = PurchaseOrderStatus.CARGO_READY;
		cargoReadyDate = date;
	}

	/** 배정 여부는 호출자가 PO 행을 잠근 상태에서 확인해 넘긴다. */
	void cancel(boolean hasAllocations) {
		if (status == PurchaseOrderStatus.CANCELLED) {
			return;
		}
		if (hasAllocations) {
			throw new BusinessException(HttpStatus.CONFLICT, "PO_HAS_ALLOCATIONS",
					"배정된 품목이 있는 발주는 취소할 수 없습니다. 먼저 부킹에서 배정을 해제하세요.");
		}
		status = PurchaseOrderStatus.CANCELLED;
	}

}
