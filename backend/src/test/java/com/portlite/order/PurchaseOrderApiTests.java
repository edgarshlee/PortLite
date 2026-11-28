package com.portlite.order;

import static com.portlite.ApiTestSupport.OPERATOR;
import static com.portlite.ApiTestSupport.SHIPPER1;
import static com.portlite.ApiTestSupport.SHIPPER2;
import static com.portlite.ApiTestSupport.bearer;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.portlite.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PurchaseOrderApiTests {

	@Autowired
	MockMvc mvc;

	OrderTestSupport support;

	@BeforeEach
	void setUp() {
		support = new OrderTestSupport(mvc);
	}

	@Test
	void 발주를_등록하면_라인_순서대로_번호를_매기고_같은_번호는_다시_등록할_수_없다() throws Exception {
		String poNumber = OrderTestSupport.uniquePoNumber();
		String body = """
				{"poNumber":" %s ","supplierName":"Shenzhen Bright","lines":[
				 {"sku":"LED-40W","description":"LED 패널","quantity":100},
				 {"sku":"DRV-01","description":"드라이버","quantity":300}]}""".formatted(poNumber);

		register(SHIPPER1, body).andExpect(status().isCreated())
			.andExpect(jsonPath("$.poNumber").value(poNumber))
			.andExpect(jsonPath("$.status").value("OPEN"))
			.andExpect(jsonPath("$.cargoReadyDate").isEmpty())
			.andExpect(jsonPath("$.lines[0].lineNo").value(1))
			.andExpect(jsonPath("$.lines[1].lineNo").value(2))
			.andExpect(jsonPath("$.lines[1].quantity").value(300))
			.andExpect(jsonPath("$.lines[1].allocatedQuantity").value(0))
			.andExpect(jsonPath("$.lines[1].remainingQuantity").value(300))
			.andExpect(jsonPath("$.lines[1].allocations").isEmpty());

		register(SHIPPER1, body).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PO_NUMBER_DUPLICATE"));
		// 발주번호는 화주별로만 유일하다
		register(SHIPPER2, body).andExpect(status().isCreated());
	}

	@Test
	void 입력_형식이_틀리거나_운영자가_등록하면_거부한다() throws Exception {
		register(SHIPPER1, """
				{"poNumber":"%s","supplierName":"A","lines":[]}""".formatted(OrderTestSupport.uniquePoNumber()))
			.andExpect(status().isBadRequest());
		register(SHIPPER1, """
				{"poNumber":"%s","supplierName":"A","lines":[{"sku":"X","description":"x","quantity":0}]}"""
			.formatted(OrderTestSupport.uniquePoNumber()))
			.andExpect(status().isBadRequest());
		register(OPERATOR, """
				{"poNumber":"%s","supplierName":"A","lines":[{"sku":"X","description":"x","quantity":1}]}"""
			.formatted(OrderTestSupport.uniquePoNumber()))
			.andExpect(status().isForbidden());
	}

	@Test
	void 출고_확정은_날짜를_갱신하고_취소된_발주는_확정할_수_없다() throws Exception {
		long poId = support.createPo(SHIPPER1, 10);

		support.cargoReady(SHIPPER1, poId, "2026-12-05").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CARGO_READY"))
			.andExpect(jsonPath("$.cargoReadyDate").value("2026-12-05"));
		support.cargoReady(SHIPPER1, poId, "2026-12-08").andExpect(status().isOk())
			.andExpect(jsonPath("$.cargoReadyDate").value("2026-12-08"));

		for (int i = 0; i < 2; i++) {
			cancel(SHIPPER1, poId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
		}
		support.cargoReady(SHIPPER1, poId, "2026-12-09").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PO_CANCELLED"));
	}

	@Test
	void 화주는_본인_발주만_보고_운영자는_전체를_조회만_한다() throws Exception {
		long poId = support.createPo(SHIPPER1, 10);

		mvc.perform(get("/api/purchase-orders/" + poId).header("Authorization", bearer(mvc, SHIPPER2)))
			.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PO_NOT_FOUND"));
		support.cargoReady(SHIPPER2, poId, "2026-12-05").andExpect(status().isNotFound());
		cancel(SHIPPER2, poId).andExpect(status().isNotFound());
		mvc.perform(get("/api/purchase-orders").header("Authorization", bearer(mvc, SHIPPER2)))
			.andExpect(jsonPath("$[*].id", not(hasItem((int) poId))));

		mvc.perform(get("/api/purchase-orders/" + poId).header("Authorization", bearer(mvc, OPERATOR)))
			.andExpect(status().isOk());
		mvc.perform(get("/api/purchase-orders").param("status", "OPEN").header("Authorization", bearer(mvc, OPERATOR)))
			.andExpect(jsonPath("$[*].id", hasItem((int) poId)));
		mvc.perform(get("/api/purchase-orders").param("status", "CARGO_READY")
				.header("Authorization", bearer(mvc, OPERATOR)))
			.andExpect(jsonPath("$[*].id", not(hasItem((int) poId))));
		support.cargoReady(OPERATOR, poId, "2026-12-05").andExpect(status().isForbidden());
		cancel(OPERATOR, poId).andExpect(status().isForbidden());
	}

	private ResultActions register(String email, String body) throws Exception {
		return mvc.perform(post("/api/purchase-orders").header("Authorization", bearer(mvc, email))
			.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions cancel(String email, long poId) throws Exception {
		return mvc.perform(post("/api/purchase-orders/" + poId + "/cancel").header("Authorization", bearer(mvc, email)));
	}

}
