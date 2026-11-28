package com.portlite.order;

import java.io.Serializable;
import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;

import com.portlite.identity.Role;

/** "부킹 X에 PO 라인 Y를 N개 싣는다". 해제는 행 삭제이므로 남은 행은 모두 유효하다. */
@Entity
@IdClass(PoAllocation.Key.class)
class PoAllocation {

	@Id
	Long bookingId;

	@Id
	Long poLineId;

	int quantity;

	/** 이 부킹 배정을 마지막으로 저장한 사용자 */
	Long allocatedBy;

	@Enumerated(EnumType.STRING)
	Role allocatedByRole;

	Instant allocatedAt;

	protected PoAllocation() {
	}

	PoAllocation(long bookingId, long poLineId, int quantity, long allocatedBy, Role allocatedByRole, Instant now) {
		this.bookingId = bookingId;
		this.poLineId = poLineId;
		this.quantity = quantity;
		this.allocatedBy = allocatedBy;
		this.allocatedByRole = allocatedByRole;
		this.allocatedAt = now;
	}

	record Key(Long bookingId, Long poLineId) implements Serializable {
	}

}
