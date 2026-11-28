package com.portlite.order;

import static com.portlite.ApiTestSupport.OPERATOR;
import static com.portlite.ApiTestSupport.SHIPPER1;
import static com.portlite.ApiTestSupport.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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

/** plan.md 4장 동시성 표의 시나리오를 실제 동시 요청으로 확인한다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AllocationConcurrencyTests {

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
	void 여러_부킹이_같은_라인에_동시에_배정해도_발주_수량을_넘지_않는다() throws Exception {
		long line = support.readyLines(SHIPPER1, 100)[0];
		List<Long> bookings = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			bookings.add(support.createBooking(SHIPPER1));
		}
		String token = bearer(mvc, SHIPPER1);

		List<Integer> statuses = concurrently(bookings.stream()
			.<Callable<Integer>>map(booking -> () -> allocate(token, booking, line, 30)).toList());

		// 30 × 3 = 90까지만 들어가고 네 번째는 잔량 10으로 거부된다
		assertThat(statuses).filteredOn(s -> s == 200).hasSize(3);
		assertThat(statuses).filteredOn(s -> s == 409).hasSize(1);
		assertThat(allocated(line)).isEqualTo(90);
	}

	@Test
	void 배정과_부킹_거절이_겹쳐도_거절된_부킹에_배정이_남지_않는다() throws Exception {
		String shipper = bearer(mvc, SHIPPER1);
		String operator = bearer(mvc, OPERATOR);
		for (int round = 0; round < 5; round++) {
			long line = support.readyLines(SHIPPER1, 10)[0];
			long booking = support.createBooking(SHIPPER1);

			concurrently(List.of(() -> allocate(shipper, booking, line, 5),
					() -> mvc.perform(post("/api/bookings/" + booking + "/reject").header("Authorization", operator)
						.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"동시성\"}"))
						.andExpect(status().isOk()).andReturn().getResponse().getStatus()));

			assertThat(allocated(line)).isZero();
		}
	}

	@Test
	void 배정과_선적_취소가_겹쳐도_취소된_선적에_배정이_남지_않는다() throws Exception {
		String shipper = bearer(mvc, SHIPPER1);
		String operator = bearer(mvc, OPERATOR);
		for (int round = 0; round < 5; round++) {
			long line = support.readyLines(SHIPPER1, 10)[0];
			long booking = support.createBooking(SHIPPER1);
			String approved = mvc.perform(post("/api/bookings/" + booking + "/approve").header("Authorization", operator))
				.andReturn().getResponse().getContentAsString();
			int shipmentId = JsonPath.read(approved, "$.shipment.id");

			concurrently(List.of(() -> allocate(shipper, booking, line, 5),
					() -> mvc.perform(post("/api/shipments/" + shipmentId + "/cancel").header("Authorization", operator))
						.andExpect(status().isOk()).andReturn().getResponse().getStatus()));

			assertThat(allocated(line)).isZero();
		}
	}

	private int allocate(String token, long bookingId, long lineId, int quantity) throws Exception {
		return mvc.perform(put("/api/bookings/" + bookingId + "/allocations").header("Authorization", token)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"lines\":[{\"poLineId\":%d,\"quantity\":%d}]}".formatted(lineId, quantity)))
			.andReturn().getResponse().getStatus();
	}

	private long allocated(long lineId) {
		return jdbc.queryForObject("SELECT coalesce(sum(quantity), 0) FROM po_allocation WHERE po_line_id = ?",
				Long.class, lineId);
	}

	/** 모든 작업을 동시에 출발시킨다. 예외가 나면 테스트가 실패한다. */
	private static <T> List<T> concurrently(List<Callable<T>> tasks) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<T>> futures = new ArrayList<>();
			for (Callable<T> task : tasks) {
				futures.add(pool.submit(() -> {
					start.await();
					return task.call();
				}));
			}
			start.countDown();
			List<T> results = new ArrayList<>();
			for (Future<T> future : futures) {
				results.add(future.get(30, TimeUnit.SECONDS));
			}
			return results;
		}
		finally {
			pool.shutdownNow();
		}
	}

}
