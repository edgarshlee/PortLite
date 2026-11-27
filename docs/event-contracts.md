# 이벤트 계약

백엔드와 선사 시뮬레이터가 Kafka로 주고받는 메시지 계약이다. 모든 메시지는 JSON(UTF-8)이고, 시각은 ISO-8601 UTC(`2026-12-01T09:00:00Z`)로 표기한다.

## 1. 토픽

| 토픽 | 방향 | 키 | 파티션 | 용도 |
|------|------|----|--------|------|
| `carrier.booking.requests` | 백엔드 → 시뮬레이터 | `carrierBookingRef` | 3 | 선적 부킹·취소 전달 |
| `carrier.tracking.events` | 시뮬레이터 → 백엔드 | `carrierBookingRef` | 3 | 선사 추적 이벤트 |
| `carrier.tracking.events.dlq` | 백엔드 → 운영자 | 원본 키 | 3 | 처리 실패 이벤트 보관 |

같은 토픽에서 같은 선적 키를 가진 메시지는 같은 파티션에 기록되며, 소비자는 파티션 오프셋 순서로 읽는다. 발행 순서와 실제 이벤트 발생 순서는 달라질 수 있다. 토픽은 백엔드 기동 시 `NewTopic` 빈으로 생성한다.

## 2. 백엔드 → 시뮬레이터

선적을 생성하는 부킹 승인 및 선적 취소 트랜잭션에서 Outbox에 기록하고, 커밋된 후에 발행한다([ADR-0001](adr/0001-simulator-integration-kafka-outbox.md)). 재발행에는 최초 `messageId`를 사용한다. 시뮬레이터의 중복 제거와 복구는 6장을 따른다.

### SHIPMENT_BOOKED
```json
{
  "messageId": "6f1c2c1e-...",
  "messageType": "SHIPMENT_BOOKED",
  "schemaVersion": 1,
  "carrierBookingRef": "PLC0000001",
  "pol": "KRPUS",
  "pod": "USLAX",
  "plannedEtd": "2026-12-10",
  "originalEta": "2026-12-24T00:00:00Z",
  "mode": "FCL",
  "containers": [{ "containerType": "40HC", "quantity": 2 }],
  "cbm": null,
  "weightKg": null
}
```

### SHIPMENT_CANCELLED
```json
{ "messageId": "...", "messageType": "SHIPMENT_CANCELLED", "schemaVersion": 1, "carrierBookingRef": "PLC0000001" }
```
시뮬레이터는 취소된 선적의 이벤트 생성을 멈춘다. 취소 전에 이미 발행된 이벤트는 백엔드가 `IGNORED`로 처리한다.

## 3. 시뮬레이터 → 백엔드

### 공통 필드 (모두 필수)

| 필드 | 타입 | 설명 |
|------|------|------|
| `eventId` | UUID | 멱등 키. 재발행할 때도 같은 값을 쓴다 |
| `eventType` | string | 아래 4종 중 하나 |
| `schemaVersion` | int | 현재 `1` |
| `carrierBookingRef` | string | 메시지 키와 같아야 한다 |
| `occurredAt` | instant | 선사 기준 발생 시각 |

### 유형별 필수 필드

| eventType | 필드 | 검증 |
|-----------|------|------|
| `VESSEL_DEPARTED` | `portCode`, `vesselName`, `voyageNo` | `portCode = shipment.pol` |
| `VESSEL_ARRIVED` | `portCode` | `portCode = shipment.pod` |
| `ETA_UPDATED` | `newEta`(instant), `reason`(선택) | `newEta > occurredAt`가 아니어도 허용(도착 직전 갱신) |
| `POSITION_REPORTED` | `latitude`(-90~90), `longitude`(-180~180) | 범위 |

```json
{
  "eventId": "0b7e...",
  "eventType": "ETA_UPDATED",
  "schemaVersion": 1,
  "carrierBookingRef": "PLC0000001",
  "occurredAt": "2026-12-15T03:00:00Z",
  "newEta": "2026-12-27T00:00:00Z",
  "reason": "PORT_CONGESTION"
}
```

상태 전이 규칙은 [domain-model.md 5장](domain-model.md#5-선적shipment)을 따른다.

## 4. 소비 처리 (tracking 모듈)

아래 단계를 하나의 DB 트랜잭션으로 처리한다.

1. 메시지를 역직렬화하고 계약을 검증한다. 실패하면 재시도하지 않고 DLQ로 보낸다.
2. `carrier_event.event_id`가 이미 있으면 중복이므로 아무것도 하지 않고 커밋한다.
3. `carrierBookingRef`로 선적을 조회한다. 없으면 재시도하지 않고 DLQ로 보낸다.
4. 선적에 종속된 계약(출항·도착 항구 등)을 검증한다. 실패하면 DLQ 대상으로 분류한다. 검증을 통과하면 shipment 모듈의 공개 API로 전이를 적용하고 결과(`APPLIED`, `TIMELINE_ONLY`, `IGNORED`)를 받는다.
5. `carrier_event`에 결과와 함께 저장한다. 이 기록이 멱등 처리 기록과 타임라인을 겸한다.

- 정상 처리의 Kafka 오프셋은 DB 커밋 후에 커밋한다(`AckMode.RECORD`). 실패 처리의 오프셋은 5장을 따른다.
- DB 커밋과 오프셋 커밋 사이에 장애가 나면 메시지를 다시 받게 된다. 이 경우 2단계에서 중복으로 걸러진다.

## 5. 실패 처리와 DLQ

Spring Kafka의 `DefaultErrorHandler`와 `DeadLetterPublishingRecoverer`를 사용하고, 대상 토픽을 `carrier.tracking.events.dlq`로 지정한다. DLQ 발행 성공이 확인된 뒤에만 원본 오프셋을 커밋한다. 발행 실패나 확인 시간 초과는 복구 실패로 처리해 원본을 다시 소비할 수 있게 한다.

| 실패 유형 | 예 | 처리 |
|-----------|----|------|
| 재시도 가능 | DB 일시 장애, 낙관적 락 충돌 | 1초 간격으로 3회 재시도 후 DLQ |
| 재시도 불가 | JSON 형식 오류, 필수 필드 누락, 미지원 `schemaVersion`, 알 수 없는 참조 키, 포트 불일치 | 즉시 DLQ |

DLQ 메시지는 원본 키와 값을 그대로 보존한다. 실패 사유는 헤더에 담긴다.
- `kafka_dlt-exception-fqcn`
- `kafka_dlt-exception-message`
- `kafka_dlt-original-topic`
- `kafka_dlt-original-partition`
- `kafka_dlt-original-offset`

**재처리**: 계약에 맞게 복구할 수 있고 원래 키와 유효한 `eventId`를 확인할 수 있는 메시지만 해당 키와 ID로 `carrier.tracking.events`에 다시 발행한다. 이미 처리된 ID는 멱등 처리로 걸러진다. 키나 `eventId`가 누락되었거나 유효하지 않은 원문은 DLQ에 보관하고, 올바른 원본을 확보했을 때 발행한다. M3에서 재발행 명령과 DLQ 발행 실패 시 원본 오프셋이 유지되는지를 확인하는 절차를 README에 기록한다.

## 6. 시뮬레이터 동작

- `carrier.booking.requests`를 소비해 선적별 시나리오를 실행한다.
- 시간은 압축해서 진행한다. 설정값 `simulator.seconds-per-day`의 기본값은 10초다.
- `occurredAt`은 시뮬레이션 시계 기준이다. `plannedEtd`부터 시작해 압축된 시간만큼 진행한다.
- 시나리오는 `carrierBookingRef` 해시로 결정한다. 데모용 API로 지정할 수도 있다.
- 시뮬레이터는 PostgreSQL의 전용 스키마에 처리한 `messageId`, 선적별 시나리오와 발행 진행 상태를 보존한다. 부킹 요청을 처리할 때 이벤트별 예약 시각·페이로드·`eventId`를 함께 확정한 후 요청 오프셋을 커밋한다.
- 재시작하면 미발행 이벤트부터 이어간다. 각 이벤트는 Kafka 발행 확인 후 발행 완료로 표시하며, 확인 이후 진행 상태 저장 전에 중단되면 저장된 동일 `eventId`로 재발행한다.
- 취소 요청은 시나리오 생성 전이라도 `carrierBookingRef`별 취소 상태를 저장하고 남은 예약을 중지한다. 이후 도착한 `SHIPMENT_BOOKED`는 취소 상태를 유지한다. 취소와 이미 시작된 발행이 겹치는 경우에는 백엔드의 `CANCELLED` 규칙을 적용한다.
- 요청 오프셋 커밋 직후 재시작, 이벤트 발행 확인 직후 재시작, 취소 후 늦은 부킹 요청을 통합 테스트로 검증한다.

| 시나리오 | 이벤트 흐름 |
|----------|-------------|
| `NORMAL` | 출항 → 위치 보고(하루 1회) → 도착 |
| `DELAYED` | 출항 → ETA 3일 연장 → 도착 |
| `RECOVERED` | 출항 → ETA 3일 연장 → ETA 원복 → 도착 |
| `OUT_OF_ORDER` | 도착 이벤트를 출항 이벤트보다 먼저 발행 |
| `DUPLICATE` | 같은 `eventId`를 두 번 발행 |
| `MALFORMED` | 유효한 `eventId`를 유지하고 유형별 필수 필드를 하나 뺀 이벤트를 1건 발행해 DLQ 재처리를 시연 |
