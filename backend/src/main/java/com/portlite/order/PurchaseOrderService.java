package com.portlite.order;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.portlite.booking.BookingApi;
import com.portlite.booking.BookingApi.BookingRef;
import com.portlite.booking.BookingStatus;
import com.portlite.common.BusinessException;
import com.portlite.identity.CurrentUser;
import com.portlite.order.PurchaseOrderController.NewPurchaseOrder;
import com.portlite.shipment.ShipmentApi;
import com.portlite.shipment.ShipmentApi.ShipmentRef;
import org.hibernate.exception.ConstraintViolationException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PurchaseOrderService {

	private final PurchaseOrderRepository orders;

	private final PoAllocationRepository allocations;

	private final BookingApi bookingApi;

	private final ShipmentApi shipmentApi;

	PurchaseOrderService(PurchaseOrderRepository orders, PoAllocationRepository allocations, BookingApi bookingApi,
			ShipmentApi shipmentApi) {
		this.orders = orders;
		this.allocations = allocations;
		this.bookingApi = bookingApi;
		this.shipmentApi = shipmentApi;
	}

	@Transactional
	PurchaseOrderResponse register(CurrentUser shipper, NewPurchaseOrder request) {
		List<PoLine> lines = new ArrayList<>();
		for (int i = 0; i < request.lines().size(); i++) {
			var line = request.lines().get(i);
			lines.add(new PoLine(i + 1, line.sku().trim(), line.description().trim(), line.quantity()));
		}
		PurchaseOrder po = PurchaseOrder.register(shipper.id(), request.poNumber().trim(),
				request.supplierName().trim(), lines, Instant.now());
		try {
			orders.saveAndFlush(po);
		}
		catch (DataIntegrityViolationException failure) {
			if (isConstraint(failure, "purchase_order_number_key")) {
				throw new BusinessException(HttpStatus.CONFLICT, "PO_NUMBER_DUPLICATE",
						"이미 등록한 발주번호입니다: " + po.poNumber);
			}
			throw failure;
		}
		return toResponses(List.of(po)).get(0);
	}

	// shortcut: 페이지 없이 전체를 반환, 데이터가 많아지면 Pageable 적용
	@Transactional(readOnly = true)
	List<PurchaseOrderResponse> list(CurrentUser user, PurchaseOrderStatus status) {
		List<PurchaseOrder> found = (user.isOperator() ? orders.findAllByOrderByIdDesc()
				: orders.findByShipperIdOrderByIdDesc(user.id())).stream()
			.filter(po -> status == null || po.status == status)
			.toList();
		return toResponses(found);
	}

	@Transactional(readOnly = true)
	PurchaseOrderResponse get(CurrentUser user, long id) {
		PurchaseOrder po = orders.findById(id).filter(o -> user.canView(o.shipperId)).orElseThrow(PurchaseOrderService::notFound);
		return toResponses(List.of(po)).get(0);
	}

	@Transactional
	PurchaseOrderResponse markCargoReady(CurrentUser shipper, long id, LocalDate date) {
		PurchaseOrder po = lockOwned(shipper, id);
		po.markCargoReady(date);
		return toResponses(List.of(po)).get(0);
	}

	@Transactional
	PurchaseOrderResponse cancel(CurrentUser shipper, long id) {
		PurchaseOrder po = lockOwned(shipper, id);
		// PO 행 잠금이 배정 변경과 직렬화하므로 이 시점의 배정 유무가 확정이다
		po.cancel(allocations.existsByPoLineIdIn(po.lines.stream().map(l -> l.id).toList()));
		return toResponses(List.of(po)).get(0);
	}

	private PurchaseOrder lockOwned(CurrentUser shipper, long id) {
		return orders.findForUpdate(id).filter(o -> o.shipperId == shipper.id()).orElseThrow(PurchaseOrderService::notFound);
	}

	/** 라인별 배정과 부킹·선적 번호를 일괄 조회해 붙인다. */
	private List<PurchaseOrderResponse> toResponses(List<PurchaseOrder> found) {
		List<Long> lineIds = found.stream().flatMap(po -> po.lines.stream()).map(l -> l.id).toList();
		Map<Long, List<PoAllocation>> byLine = allocations.findByPoLineIdInOrderByBookingId(lineIds).stream()
			.collect(Collectors.groupingBy(a -> a.poLineId));
		List<Long> bookingIds = byLine.values().stream().flatMap(List::stream).map(a -> a.bookingId).distinct().toList();
		Map<Long, BookingRef> bookings = bookingApi.findByIds(bookingIds);
		Map<Long, ShipmentRef> shipments = shipmentApi.findByBookingIds(bookingIds);
		return found.stream().map(po -> new PurchaseOrderResponse(po.id, po.poNumber, po.shipperId, po.supplierName,
				po.status, po.cargoReadyDate, po.createdAt, po.lines.stream().map(line -> {
					List<PoLineAllocation> lineAllocations = byLine.getOrDefault(line.id, List.of()).stream()
						.map(a -> PoLineAllocation.of(bookings.get(a.bookingId), shipments.get(a.bookingId), a.quantity))
						.toList();
					int allocated = lineAllocations.stream().mapToInt(PoLineAllocation::quantity).sum();
					return new PoLineResponse(line.id, line.lineNo, line.sku, line.description, line.quantity, allocated,
							line.quantity - allocated, lineAllocations);
				}).toList())).toList();
	}

	static boolean isConstraint(DataIntegrityViolationException failure, String name) {
		for (Throwable cause = failure.getCause(); cause != null; cause = cause.getCause()) {
			if (cause instanceof ConstraintViolationException violation) {
				return name.equals(violation.getConstraintName());
			}
		}
		return false;
	}

	static BusinessException notFound() {
		return new BusinessException(HttpStatus.NOT_FOUND, "PO_NOT_FOUND", "발주를 찾을 수 없습니다.");
	}

	record PurchaseOrderResponse(long id, String poNumber, long shipperId, String supplierName,
			PurchaseOrderStatus status, LocalDate cargoReadyDate, Instant createdAt, List<PoLineResponse> lines) {
	}

	record PoLineResponse(long id, int lineNo, String sku, String description, int quantity, int allocatedQuantity,
			int remainingQuantity, List<PoLineAllocation> allocations) {
	}

	record PoLineAllocation(long bookingId, String bookingNo, BookingStatus bookingStatus, ShipmentRef shipment,
			int quantity) {

		static PoLineAllocation of(BookingRef booking, ShipmentRef shipment, int quantity) {
			return new PoLineAllocation(booking.id(), booking.bookingNo(), booking.status(), shipment, quantity);
		}

	}

}
