package com.portlite.outbox;

import java.util.UUID;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional Outbox. 호출한 트랜잭션과 함께 커밋되고, 커밋 후 릴레이(M3)가 Kafka로 발행한다.
 * [ADR-0001](docs/adr/0001-simulator-integration-kafka-outbox.md)
 */
@Component
public class Outbox {

	private final JdbcTemplate jdbc;

	private final JsonMapper json;

	Outbox(JdbcTemplate jdbc, JsonMapper json) {
		this.jdbc = jdbc;
		this.json = json;
	}

	/** 상태 변경과 메시지 기록이 어긋나지 않도록 진행 중인 트랜잭션 안에서만 기록한다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void append(UUID messageId, String topic, String key, Object payload) {
		jdbc.update("INSERT INTO outbox_event (id, topic, message_key, payload) VALUES (?, ?, ?, ?::jsonb)",
				messageId, topic, key, json.writeValueAsString(payload));
	}

}
