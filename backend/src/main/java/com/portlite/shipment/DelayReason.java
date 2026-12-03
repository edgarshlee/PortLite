package com.portlite.shipment;

/** 지연 사유(plan.md 4장). OTHER는 메모 필수. */
public enum DelayReason {
	SUPPLIER_DELAY, DOCUMENTATION, CUSTOMS, PORT_CONGESTION, VESSEL_SCHEDULE, WEATHER, OTHER
}
