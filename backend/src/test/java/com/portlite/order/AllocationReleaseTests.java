package com.portlite.order;

import static com.portlite.ApiTestSupport.OPERATOR;
import static com.portlite.ApiTestSupport.SHIPPER1;
import static com.portlite.ApiTestSupport.bearer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.portlite.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AllocationReleaseTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	OrderTestSupport support;

	@BeforeEach
	void setUp() {
		support = new OrderTestSupport(mvc);
	}

	@Test
	void 부킹을_거절하면_배정이_풀려_다른_부킹에_다시_실을_수_있다() throws Exception {
		long line = support.readyLines(SHIPPER1, 10)[0];
		long rejected = support.createBooking(SHIPPER1);
		long next = support.createBooking(SHIPPER1);
		allocate(rejected, line, 10).andExpect(status().isOk());
		allocate(next, line, 1).andExpect(status().isConflict());

		mvc.perform(post("/api/bookings/" + rejected + "/reject").header("Authorization", bearer(mvc, OPERATOR))
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"선복 부족\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));

		mvc.perform(get("/api/bookings/" + rejected + "/allocations").header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(jsonPath("$.lines").isEmpty()).andExpect(jsonPath("$.editable").value(false));
		allocate(rejected, line, 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALLOCATION_LOCKED"));
		allocate(next, line, 10).andExpect(status().isOk());
	}

	@Test
	void 선적을_취소하면_배정이_풀린다() throws Exception {
		long line = support.readyLines(SHIPPER1, 10)[0];
		long booking = support.createBooking(SHIPPER1);
		allocate(booking, line, 7).andExpect(status().isOk());
		String approved = mvc.perform(post("/api/bookings/" + booking + "/approve")
				.header("Authorization", bearer(mvc, OPERATOR)))
			.andReturn().getResponse().getContentAsString();
		int shipmentId = JsonPath.read(approved, "$.shipment.id");

		mvc.perform(post("/api/shipments/" + shipmentId + "/cancel").header("Authorization", bearer(mvc, OPERATOR)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

		mvc.perform(get("/api/purchase-orders/" + poOf(line)).header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(jsonPath("$.lines[0].remainingQuantity").value(10))
			.andExpect(jsonPath("$.lines[0].allocations").isEmpty());
		allocate(booking, line, 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALLOCATION_LOCKED"));
	}

	@Test
	void 배정이_남은_발주는_취소할_수_없고_배정을_빼면_취소된다() throws Exception {
		long line = support.readyLines(SHIPPER1, 10)[0];
		String po = poOf(line);
		long booking = support.createBooking(SHIPPER1);
		allocate(booking, line, 3).andExpect(status().isOk());

		cancelPo(po).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PO_HAS_ALLOCATIONS"));
		mvc.perform(put("/api/bookings/" + booking + "/allocations").header("Authorization", bearer(mvc, SHIPPER1))
				.contentType(MediaType.APPLICATION_JSON).content("{\"lines\":[]}"))
			.andExpect(status().isOk());
		cancelPo(po).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
		allocate(booking, line, 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PO_NOT_CARGO_READY"));
	}

	private ResultActions allocate(long bookingId, long lineId, int quantity) throws Exception {
		return mvc.perform(put("/api/bookings/" + bookingId + "/allocations").header("Authorization", bearer(mvc, SHIPPER1))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"lines\":[{\"poLineId\":%d,\"quantity\":%d}]}".formatted(lineId, quantity)));
	}

	private ResultActions cancelPo(String poId) throws Exception {
		return mvc.perform(post("/api/purchase-orders/" + poId + "/cancel").header("Authorization", bearer(mvc, SHIPPER1)));
	}

	private String poOf(long lineId) {
		return String.valueOf(jdbc.queryForObject("SELECT po_id FROM po_line WHERE id = ?", Long.class, lineId));
	}

}
