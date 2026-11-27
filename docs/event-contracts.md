# 이벤트 계약

백엔드와 선사 시뮬레이터가 Kafka로 주고받는 메시지 계약이다. 모든 메시지는 JSON(UTF-8)이고, 시각은 ISO-8601 UTC(`2026-12-01T09:00:00Z`)로 표기한다.

## 1. 토픽

| 토픽 | 방향 | 키 | 파티션 | 용도 |
|------|------|----|--------|------|
| `carrier.booking.requests` | 백엔드 → 시뮬레이터 | `carrierBookingRef` | 3 | 선적 부킹·취소 전달 |
| `carrier.tracking.events` | 시뮬레이터 → 백엔드 | `carrierBookingRef` | 3 | 선사 추적 이벤트 |
| `carrier.tracking.events.dlq` | 백엔드 → 운영자 | 원본 키 | 3 | 처리 실패 이벤트 보관 |

같은 선적의 메시지는 키가 같아 같은 파티션으로 들어간다. 따라서 선적 단위로 순서가 보장된다. 토픽은 백엔드 기동 시 `NewTopic` 빈으로 생성한다.

## 2. 백엔드 → 시뮬레이터

부킹 승인·취소 트랜잭션에서 `outbox_event`에 기록하고, 커밋된 후에 발행한다([ADR-0001](adr/0001-simulator-integration-kafka-outbox.md)).
발행은 at-least-once이므로 시뮬레이터는 `messageId`로 중복을 제거한다.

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
4. shipment 모듈의 공개 API로 전이를 적용하고 결과(`APPLIED`, `TIMELINE_ONLY`, `IGNORED`)를 받는다.
5. `carrier_event`에 결과와 함께 저장한다. 이 기록이 멱등 처리 기록과 타임라인을 겸한다.

- Kafka 오프셋은 DB 커밋 후에 커밋한다(`AckMode.RECORD`).
- DB 커밋과 오프셋 커밋 사이에 장애가 나면 메시지를 다시 받게 된다. 이 경우 2단계에서 중복으로 걸러진다.

## 5. 실패 처리와 DLQ

Spring Kafka의 `DefaultErrorHandler`와 `DeadLetterPublishingRecoverer`를 쓴다.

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

**재처리**: 원인을 해결한 뒤 DLQ 메시지를 원래의 키와 `eventId` 그대로 `carrier.tracking.events`에 다시 발행한다. 이미 처리된 이벤트라면 멱등 처리로 걸러진다. 구체적인 명령은 M3에서 README에 기록한다.

## 6. 시뮬레이터 동작

- `carrier.booking.requests`를 소비해 선적별 시나리오를 실행한다.
- 시간은 압축해서 진행한다. 설정값 `simulator.seconds-per-day`의 기본값은 10초다.
- `occurredAt`은 시뮬레이션 시계 기준이다. `plannedEtd`부터 시작해 압축된 시간만큼 진행한다.
- 시나리오는 `carrierBookingRef` 해시로 결정한다. 데모용 API로 지정할 수도 있다.

| 시나리오 | 이벤트 흐름 |
|----------|-------------|
| `NORMAL` | 출항 → 위치 보고(하루 1회) → 도착 |
| `DELAYED` | 출항 → ETA 3일 연장 → 도착 |
| `RECOVERED` | 출항 → ETA 3일 연장 → ETA 원복 → 도착 |
| `OUT_OF_ORDER` | 도착 이벤트를 출항 이벤트보다 먼저 발행 |
| `DUPLICATE` | 같은 `eventId`를 두 번 발행 |
| `MALFORMED` | 필수 필드를 뺀 이벤트를 1건 발행(DLQ 시연) |
