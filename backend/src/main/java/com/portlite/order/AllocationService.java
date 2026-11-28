package com.portlite.order;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.portlite.booking.BookingApi;
import com.portlite.booking.BookingApi.BookingRef;
import com.portlite.booking.BookingStatus;
import com.portlite.common.BusinessException;
import com.portlite.identity.CurrentUser;
import com.portlite.identity.Role;
import com.portlite.order.AllocationController.LineQuantity;
import com.portlite.order.PoAllocationRepository.LineTotal;
import com.portlite.shipment.ShipmentApi;
import com.portlite.shipment.ShipmentApi.ShipmentRef;
import com.portlite.shipment.ShipmentStatus;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 부킹에 PO 라인 수량을 배정한다. 규칙은 docs/po-booking-shipment/plan.md 4장. */
@Service
class AllocationService {

	private final PoAllocationRepository allocations;

	private final PoLineRepository lines;

	private final PurchaseOrderRepository orders;

	private final BookingApi bookingApi;

	private final ShipmentApi shipmentApi;

	AllocationService(PoAllocationRepository allocations, PoLineRepository lines, PurchaseOrderRepository orders,
			BookingApi bookingApi, ShipmentApi shipmentApi) {
		this.allocations = allocations;
		this.lines = lines;
		this.orders = orders;
		this.bookingApi = bookingApi;
		this.shipmentApi = shipmentApi;
	}

	@Transactional(readOnly = true)
	BookingAllocations get(CurrentUser user, long bookingId) {
		BookingRef booking = bookingApi.findByIds(List.of(bookingId)).get(bookingId);
		if (booking == null || !user.canView(booking.shipperId())) {
			throw bookingNotFound();
		}
		return toResponse(booking, shipmentApi.findByBookingId(bookingId).orElse(null));
	}

	/**
	 * 부킹의 배정 전체를 요청 내용으로 바꾼다. 잠금 순서는 부킹 → 선적 → PO(id 오름차순)로 고정해
	 * 거절·취소·다른 배정과 겹쳐도 순서대로 처리되고 교착이 나지 않는다.
	 */
	@Transactional
	BookingAllocations replace(CurrentUser user, long bookingId, List<LineQuantity> requested) {
		BookingRef booking = bookingApi.lockForAllocation(bookingId)
			.filter(b -> user.canView(b.shipperId()))
			.orElseThrow(AllocationService::bookingNotFound);
		ShipmentRef shipment = shipmentApi.lockByBookingId(bookingId).orElse(null);
		if (!editable(booking, shipment)) {
			throw new BusinessException(HttpStatus.CONFLICT, "ALLOCATION_LOCKED",
					"출항했거나 취소·거절된 부킹은 배정을 바꿀 수 없습니다: " + booking.bookingNo()
							+ (shipment == null ? " (부킹 " + booking.status() + ")" : " (선적 " + shipment.status() + ")"));
		}
		var lineIds = requested.stream().map(LineQuantity::poLineId).toList();
		if (new HashSet<>(lineIds).size() != lineIds.size()) {
			throw new BusinessException(HttpStatus.BAD_REQUEST, "DUPLICATE_PO_LINE", "같은 발주 라인이 두 번 들어 있습니다.");
		}
		Map<Long, PoLine> found = lines.findAllById(lineIds).stream().collect(Collectors.toMap(l -> l.id, Function.identity()));
		Map<Long, PurchaseOrder> pos = found.values().stream().map(l -> l.poId).distinct().sorted()
			.map(poId -> orders.findForUpdate(poId).orElseThrow())
			.collect(Collectors.toMap(po -> po.id, Function.identity()));
		for (Long lineId : lineIds) {
			PoLine line = found.get(lineId);
			// 운영자가 바꿔도 실을 수 있는 품목은 부킹 화주의 발주뿐이다
			if (line == null || pos.get(line.poId).shipperId != booking.shipperId()) {
				throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PO_LINE_NOT_FOUND",
						"발주 라인을 찾을 수 없습니다: " + lineId);
			}
			PurchaseOrder po = pos.get(line.poId);
			if (po.status != PurchaseOrderStatus.CARGO_READY) {
				throw new BusinessException(HttpStatus.CONFLICT, "PO_NOT_CARGO_READY",
						"출고 확정된 발주만 배정할 수 있습니다: " + po.poNumber + " (" + po.status + ")");
			}
		}
		// PO 행을 잠근 뒤에 합계를 읽어야 동시 배정의 결과가 반영된다
		Map<Long, Long> elsewhere = allocations.sumByLineExcludingBooking(lineIds, bookingId).stream()
			.collect(Collectors.toMap(LineTotal::poLineId, LineTotal::quantity));
		for (LineQuantity request : requested) {
			PoLine line = found.get(request.poLineId());
			long others = elsewhere.getOrDefault(line.id, 0L);
			if (others + request.quantity() > line.quantity) {
				throw new BusinessException(HttpStatus.CONFLICT, "ALLOCATION_EXCEEDS_ORDER",
						"배정 수량이 발주 잔량을 넘습니다: %s 라인 %d (발주 %d, 다른 부킹 배정 %d, 요청 %d)".formatted(
								pos.get(line.poId).poNumber, line.lineNo, line.quantity, others, request.quantity()));
			}
		}
		allocations.deleteByBookingId(bookingId);
		Instant now = Instant.now();
		allocations.saveAll(requested.stream()
			.map(r -> new PoAllocation(bookingId, r.poLineId(), r.quantity(), user.id(), user.role(), now))
			.toList());
		allocations.flush();
		return toResponse(booking, shipment);
	}

	/** 부킹 PENDING, 또는 승인 후 선적이 출항 전(BOOKED)일 때만 바꿀 수 있다. */
	static boolean editable(BookingRef booking, ShipmentRef shipment) {
		return switch (booking.status()) {
			case PENDING -> true;
			case APPROVED -> shipment != null && shipment.status() == ShipmentStatus.BOOKED;
			case REJECTED -> false;
		};
	}

	private BookingAllocations toResponse(BookingRef booking, ShipmentRef shipment) {
		List<PoAllocation> rows = allocations.findByBookingId(booking.id());
		Map<Long, PoLine> byId = lines.findAllById(rows.stream().map(a -> a.poLineId).toList()).stream()
			.collect(Collectors.toMap(l -> l.id, Function.identity()));
		Map<Long, PurchaseOrder> pos = orders.findAllById(byId.values().stream().map(l -> l.poId).distinct().toList())
			.stream().collect(Collectors.toMap(po -> po.id, Function.identity()));
		List<AllocatedLine> allocated = rows.stream().map(a -> {
			PoLine line = byId.get(a.poLineId);
			PurchaseOrder po = pos.get(line.poId);
			return new AllocatedLine(line.id, po.id, po.poNumber, po.supplierName, line.lineNo, line.sku,
					line.description, a.quantity);
		}).sorted(Comparator.comparing(AllocatedLine::poId).thenComparing(AllocatedLine::lineNo)).toList();
		PoAllocation last = rows.isEmpty() ? null : rows.get(0);
		return new BookingAllocations(booking.id(), booking.bookingNo(), booking.status(), shipment,
				editable(booking, shipment), last == null ? null : last.allocatedBy,
				last == null ? null : last.allocatedByRole, last == null ? null : last.allocatedAt, allocated);
	}

	private static BusinessException bookingNotFound() {
		return new BusinessException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "부킹을 찾을 수 없습니다.");
	}

	record BookingAllocations(long bookingId, String bookingNo, BookingStatus bookingStatus, ShipmentRef shipment,
			boolean editable, Long updatedBy, Role updatedByRole, Instant updatedAt, List<AllocatedLine> lines) {
	}

	record AllocatedLine(long poLineId, long poId, String poNumber, String supplierName, int lineNo, String sku,
			String description, int quantity) {
	}

}
