package com.portlite.shipment;

import static com.portlite.ApiTestSupport.OPERATOR;
import static com.portlite.ApiTestSupport.SHIPPER1;
import static com.portlite.ApiTestSupport.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.portlite.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** plan.md 6장: 같은 선적의 출항 기록과 취소는 선적 행 잠금으로 순서대로 처리된다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MilestoneConcurrencyTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void 출항_기록과_취소가_겹쳐도_둘_중_하나만_성공하고_이력과_상태가_일치한다() throws Exception {
		ShipmentTestSupport support = new ShipmentTestSupport(mvc);
		String operator = bearer(mvc, OPERATOR);
		for (int round = 0; round < 5; round++) {
			long shipmentId = support.approvedShipment(SHIPPER1, LocalDate.now(ZoneOffset.UTC).plusDays(10))[0];

			List<Integer> statuses = concurrently(List.of(
					() -> support.actual(operator, shipmentId, "DEPARTURE",
							MilestoneApiTests.actual(Instant.now().minusSeconds(60), null, null))
						.andReturn().getResponse().getStatus(),
					() -> mvc.perform(post("/api/shipments/" + shipmentId + "/cancel").header("Authorization", operator))
						.andReturn().getResponse().getStatus()));

			String status = jdbc.queryForObject("SELECT status FROM shipment WHERE id = ?", String.class, shipmentId);
			int departures = jdbc.queryForObject("""
					SELECT count(*) FROM shipment_milestone_change
					WHERE shipment_id = ? AND subject = 'DEPARTURE' AND change_type = 'ACTUAL'""", Integer.class, shipmentId);
			if (status.equals("DEPARTED")) {
				assertThat(statuses).containsExactly(200, 409);
				assertThat(departures).isEqualTo(1);
			}
			else {
				assertThat(status).isEqualTo("CANCELLED");
				assertThat(statuses).containsExactly(409, 200);
				assertThat(departures).isZero();
			}
		}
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
