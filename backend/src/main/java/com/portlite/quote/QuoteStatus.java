package com.portlite.quote;

public enum QuoteStatus {
	ISSUED, ACCEPTED,
	/** 저장하지 않는다. ISSUED이면서 유효기간이 지난 견적을 응답에서 표시할 때만 쓴다. */
	EXPIRED
}
