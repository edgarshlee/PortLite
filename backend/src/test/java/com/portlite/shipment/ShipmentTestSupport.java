package com.portlite.shipment;

import static com.portlite.ApiTestSupport.OPERATOR;
import static com.portlite.ApiTestSupport.bearer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import com.jayway.jsonpath.JsonPath;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 선적 준비(견적 → 부킹 → 운영자 승인)와 마일스톤 API 호출 모음. */
class ShipmentTestSupport {

	private final MockMvc mvc;

	ShipmentTestSupport(MockMvc mvc) {
		this.mvc = mvc;
	}

	/** 화주의 승인된 선적을 만들고 [선적 id, 부킹 id]를 돌려준다. KRPUS → USLAX FCL */
	long[] approvedShipment(String shipper, LocalDate etd) throws Exception {
		String quote = mvc.perform(post("/api/quotes").header("Authorization", bearer(mvc, shipper))
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"pol":"KRPUS","pod":"USLAX","mode":"FCL","containers":[{"containerType":"20GP","quantity":1}],"etd":"%s"}"""
					.formatted(etd)))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		String booking = mvc.perform(post("/api/bookings").header("Authorization", bearer(mvc, shipper))
				.contentType(MediaType.APPLICATION_JSON).content("{\"quoteId\":" + JsonPath.read(quote, "$.id") + "}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		long bookingId = ((Number) JsonPath.read(booking, "$.id")).longValue();
		String approved = mvc.perform(post("/api/bookings/" + bookingId + "/approve").header("Authorization", bearer(mvc, OPERATOR)))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return new long[] { ((Number) JsonPath.read(approved, "$.shipment.id")).longValue(), bookingId };
	}

	ResultActions plan(String token, long shipmentId, String code, String body) throws Exception {
		return send(post("/api/shipments/%d/milestones/%s/plan".formatted(shipmentId, code)), token, body);
	}

	ResultActions actual(String token, long shipmentId, String code, String body) throws Exception {
		return send(post("/api/shipments/%d/milestones/%s/actual".formatted(shipmentId, code)), token, body);
	}

	ResultActions undo(String token, long shipmentId, String code, String body) throws Exception {
		return send(post("/api/shipments/%d/milestones/%s/undo".formatted(shipmentId, code)), token, body);
	}

	ResultActions cutoffs(String token, long shipmentId, String body) throws Exception {
		return send(put("/api/shipments/%d/cutoffs".formatted(shipmentId)), token, body);
	}

	private ResultActions send(MockHttpServletRequestBuilder request,
			String token, String body) throws Exception {
		return mvc.perform(request.header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(body));
	}

}
