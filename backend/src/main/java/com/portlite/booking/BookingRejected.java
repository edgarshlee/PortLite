package com.portlite.booking;

/** 부킹 거절. 거절과 같은 트랜잭션에서 동기로 발행한다. */
public record BookingRejected(long bookingId) {
}
