package com.portlite.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** 발주 품목. 등록 후 바뀌지 않는다. */
@Entity
class PoLine {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	Long id;

	/** 쓰기는 PurchaseOrder.lines의 조인 컬럼이 담당한다 */
	@Column(name = "po_id", insertable = false, updatable = false)
	Long poId;

	int lineNo;

	String sku;

	String description;

	int quantity;

	protected PoLine() {
	}

	PoLine(int lineNo, String sku, String description, int quantity) {
		this.lineNo = lineNo;
		this.sku = sku;
		this.description = description;
		this.quantity = quantity;
	}

}
