package com.portlite.order;

import static com.portlite.ApiTestSupport.OPERATOR;
import static com.portlite.ApiTestSupport.SHIPPER1;
import static com.portlite.ApiTestSupport.SHIPPER2;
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
class AllocationApiTests {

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
	void 라인_하나를_여러_부킹에_나눠_싣고_잔량을_넘으면_거부한다() throws Exception {
		long line = support.readyLines(SHIPPER1, 100)[0];
		long first = support.createBooking(SHIPPER1);
		long second = support.createBooking(SHIPPER1);

		allocate(SHIPPER1, first, line, 60).andExpect(status().isOk())
			.andExpect(jsonPath("$.lines[0].quantity").value(60))
			.andExpect(jsonPath("$.editable").value(true))
			.andExpect(jsonPath("$.updatedByRole").value("SHIPPER"));
		allocate(SHIPPER1, second, line, 50).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ALLOCATION_EXCEEDS_ORDER"));
		allocate(SHIPPER1, second, line, 40).andExpect(status().isOk());

		String po = poOf(line);
		mvc.perform(get("/api/purchase-orders/" + po).header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(jsonPath("$.lines[0].allocatedQuantity").value(100))
			.andExpect(jsonPath("$.lines[0].remainingQuantity").value(0))
			.andExpect(jsonPath("$.lines[0].allocations[0].bookingId").value(first))
			.andExpect(jsonPath("$.lines[0].allocations[0].bookingStatus").value("PENDING"))
			.andExpect(jsonPath("$.lines[0].allocations[1].quantity").value(40));
	}

	@Test
	void 여러_발주를_한_부킹에_통합하고_교체는_멱등이다() throws Exception {
		long a = support.readyLines(SHIPPER1, 10)[0];
		long b = support.readyLines(SHIPPER1, 20)[0];
		long booking = support.createBooking(SHIPPER1);
		String body = "{\"lines\":[{\"poLineId\":%d,\"quantity\":10},{\"poLineId\":%d,\"quantity\":5}]}".formatted(b, a);

		for (int i = 0; i < 2; i++) {
			replace(SHIPPER1, booking, body).andExpect(status().isOk())
				.andExpect(jsonPath("$.lines.length()").value(2))
				.andExpect(jsonPath("$.lines[0].poLineId").value(a))
				.andExpect(jsonPath("$.lines[1].poLineId").value(b));
		}
		replace(SHIPPER1, booking, "{\"lines\":[]}").andExpect(status().isOk())
			.andExpect(jsonPath("$.lines").isEmpty())
			.andExpect(jsonPath("$.updatedBy").isEmpty());
	}

	@Test
	void 출고_확정_전이거나_중복이거나_없는_라인이면_거부하고_기존_배정은_유지한다() throws Exception {
		long ready = support.readyLines(SHIPPER1, 10)[0];
		long open = lineOf(support.createPo(SHIPPER1, 10));
		long booking = support.createBooking(SHIPPER1);
		allocate(SHIPPER1, booking, ready, 3).andExpect(status().isOk());

		allocate(SHIPPER1, booking, open, 1).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PO_NOT_CARGO_READY"));
		replace(SHIPPER1, booking, "{\"lines\":[{\"poLineId\":%d,\"quantity\":1},{\"poLineId\":%d,\"quantity\":1}]}"
			.formatted(ready, ready))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DUPLICATE_PO_LINE"));
		allocate(SHIPPER1, booking, 999_999_999L, 1).andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PO_LINE_NOT_FOUND"));
		allocate(SHIPPER1, booking, ready, 0).andExpect(status().isBadRequest());

		mvc.perform(get("/api/bookings/" + booking + "/allocations").header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(jsonPath("$.lines[0].quantity").value(3));
	}

	@Test
	void 운영자는_모든_부킹을_바꾸되_부킹_화주의_품목만_실을_수_있다() throws Exception {
		long own = support.readyLines(SHIPPER1, 10)[0];
		long others = support.readyLines(SHIPPER2, 10)[0];
		long booking = support.createBooking(SHIPPER1);

		allocate(OPERATOR, booking, own, 4).andExpect(status().isOk())
			.andExpect(jsonPath("$.updatedByRole").value("OPERATOR"))
			.andExpect(jsonPath("$.updatedBy").value(userId(OPERATOR)))
			.andExpect(jsonPath("$.updatedAt").isNotEmpty());
		allocate(OPERATOR, booking, others, 1).andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PO_LINE_NOT_FOUND"));
		allocate(SHIPPER2, booking, others, 1).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));
		mvc.perform(get("/api/bookings/" + booking + "/allocations").header("Authorization", bearer(mvc, SHIPPER2)))
			.andExpect(status().isNotFound());
		mvc.perform(get("/api/bookings/" + booking + "/allocations").header("Authorization", bearer(mvc, OPERATOR)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].quantity").value(4));
	}

	@Test
	void 승인_후_출항_전까지만_바꿀_수_있다() throws Exception {
		long line = support.readyLines(SHIPPER1, 10)[0];
		long booking = support.createBooking(SHIPPER1);
		allocate(SHIPPER1, booking, line, 2).andExpect(status().isOk());
		String approved = mvc.perform(post("/api/bookings/" + booking + "/approve")
				.header("Authorization", bearer(mvc, OPERATOR)))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		int shipmentId = JsonPath.read(approved, "$.shipment.id");

		allocate(SHIPPER1, booking, line, 5).andExpect(status().isOk())
			.andExpect(jsonPath("$.shipment.status").value("BOOKED"));
		// tracking(M3) 전이므로 출항은 DB로 만든다
		jdbc.update("UPDATE shipment SET status = 'DEPARTED' WHERE id = ?", shipmentId);
		allocate(SHIPPER1, booking, line, 6).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ALLOCATION_LOCKED"));
		mvc.perform(get("/api/bookings/" + booking + "/allocations").header("Authorization", bearer(mvc, SHIPPER1)))
			.andExpect(jsonPath("$.editable").value(false))
			.andExpect(jsonPath("$.lines[0].quantity").value(5));
	}

	private ResultActions allocate(String email, long bookingId, long lineId, int quantity) throws Exception {
		return replace(email, bookingId, "{\"lines\":[{\"poLineId\":%d,\"quantity\":%d}]}".formatted(lineId, quantity));
	}

	private ResultActions replace(String email, long bookingId, String body) throws Exception {
		return mvc.perform(put("/api/bookings/" + bookingId + "/allocations").header("Authorization", bearer(mvc, email))
			.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private String poOf(long lineId) {
		return String.valueOf(jdbc.queryForObject("SELECT po_id FROM po_line WHERE id = ?", Long.class, lineId));
	}

	private long lineOf(long poId) {
		return jdbc.queryForObject("SELECT id FROM po_line WHERE po_id = ? AND line_no = 1", Long.class, poId);
	}

	private long userId(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

}
