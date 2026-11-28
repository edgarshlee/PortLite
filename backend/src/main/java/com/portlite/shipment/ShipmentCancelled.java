package com.portlite.shipment;

/** 선적 취소. 취소와 같은 트랜잭션에서 동기로 발행한다. */
public record ShipmentCancelled(long shipmentId, long bookingId) {
}
