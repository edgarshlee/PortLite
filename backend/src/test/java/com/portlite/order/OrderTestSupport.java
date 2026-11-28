package com.portlite.order;

import static com.portlite.ApiTestSupport.bearer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** 발주·부킹 준비용 API 호출 모음. */
@Component
class OrderTestSupport {

	private final MockMvc mvc;

	OrderTestSupport(MockMvc mvc) {
		this.mvc = mvc;
	}

	static String uniquePoNumber() {
		return "PO-" + UUID.randomUUID().toString().substring(0, 8);
	}

	/** 라인마다 주어진 수량으로 발주를 만들고 id를 돌려준다. */
	long createPo(String email, int... quantities) throws Exception {
		StringBuilder lines = new StringBuilder();
		for (int i = 0; i < quantities.length; i++) {
			lines.append(i == 0 ? "" : ",")
				.append("{\"sku\":\"SKU-%d\",\"description\":\"품목 %d\",\"quantity\":%d}".formatted(i + 1, i + 1,
						quantities[i]));
		}
		String body = mvc.perform(post("/api/purchase-orders").header("Authorization", bearer(mvc, email))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"poNumber\":\"%s\",\"supplierName\":\"공급사\",\"lines\":[%s]}".formatted(uniquePoNumber(),
						lines)))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(body, "$.id")).longValue();
	}

	ResultActions cargoReady(String email, long poId, String date) throws Exception {
		return mvc.perform(post("/api/purchase-orders/" + poId + "/cargo-ready").header("Authorization", bearer(mvc, email))
			.contentType(MediaType.APPLICATION_JSON).content("{\"cargoReadyDate\":\"" + date + "\"}"));
	}

	/** 출고 확정된 발주를 만들고 라인 id들을 돌려준다. */
	long[] readyLines(String email, int... quantities) throws Exception {
		long poId = createPo(email, quantities);
		String body = cargoReady(email, poId, LocalDate.now(ZoneOffset.UTC).plusDays(3).toString())
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		long[] ids = new long[quantities.length];
		for (int i = 0; i < ids.length; i++) {
			ids[i] = ((Number) JsonPath.read(body, "$.lines[" + i + "].id")).longValue();
		}
		return ids;
	}

	/** 화주 견적을 수락해 PENDING 부킹을 만든다. */
	long createBooking(String email) throws Exception {
		String quote = mvc.perform(post("/api/quotes").header("Authorization", bearer(mvc, email))
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"pol":"KRPUS","pod":"USLAX","mode":"FCL","containers":[{"containerType":"20GP","quantity":1}],"etd":"%s"}"""
					.formatted(LocalDate.now(ZoneOffset.UTC).plusDays(10))))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		String booking = mvc.perform(post("/api/bookings").header("Authorization", bearer(mvc, email))
				.contentType(MediaType.APPLICATION_JSON).content("{\"quoteId\":" + JsonPath.read(quote, "$.id") + "}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(booking, "$.id")).longValue();
	}

}
