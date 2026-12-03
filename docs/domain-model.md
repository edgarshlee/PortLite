# 도메인 모델

M1 산출물. 견적부터 도착까지 P1 흐름의 애그리거트, 상태 전이, 데이터 구조를 정의한다.
이벤트 계약은 [event-contracts.md](event-contracts.md), 주요 결정은 [adr/](adr/)에 있다.

## 1. 이벤트 스토밍 요약

| 행위자 | 커맨드 | 애그리거트 | 도메인 이벤트 |
|--------|--------|------------|---------------|
| 화주 | 견적 요청 | Quote | QuoteIssued |
| 화주 | 견적 수락 | Quote → Booking | QuoteAccepted, BookingRequested |
| 운영자 | 부킹 승인 | Booking → Shipment | BookingApproved, ShipmentBooked → 선사 전달 |
| 운영자 | 부킹 거절 | Booking | BookingRejected |
| 운영자 | 선적 취소 | Shipment | ShipmentCancelled → 선사 전달 |
| 화주 | 발주 등록·출고 확정·취소 | PurchaseOrder | - |
| 화주·운영자 | 부킹에 품목 배정 | PurchaseOrder → PoAllocation | - (BookingRejected·ShipmentCancelled 수신 시 배정 해제) |
| 선사(시뮬레이터) | 출항 보고 | Shipment | ShipmentDeparted |
| 선사(시뮬레이터) | 도착 보고 | Shipment | ShipmentArrived |
| 선사(시뮬레이터) | ETA 변경 | Shipment | EtaChanged, (조건부) ShipmentDelayDetected / ShipmentDelayCleared |
| 선사(시뮬레이터) | 위치 보고 | Shipment | PositionReported |
| 시스템 | 지연 감지 | Notification | 화주 알림 생성 |

## 2. 모듈과 애그리거트

| 모듈 | 애그리거트 / 엔티티 | 책임 |
|------|---------------------|------|
| identity | User | 인증, 역할(SHIPPER / OPERATOR) |
| quote | RateCard, Surcharge, Quote | 운임표 관리, 견적 계산·발행·수락 |
| booking | Booking | 승인 대기 부킹, 승인·거절 |
| shipment | Shipment | 선적 상태머신, ETA·지연 판정, 선사 전달용 Outbox 기록 |
| tracking | CarrierEvent | Kafka 소비, 멱등 처리, 타임라인 |
| notification | Notification | 지연 알림 |
| order | PurchaseOrder, PoLine, PoAllocation | 발주·품목 관리, 부킹에 품목 수량 배정(분할·통합). [상세](po-booking-shipment/plan.md) |
| document (P2) | Document | 문서 업로드·생성 |

모듈 의존 방향은 `quote ← booking → shipment ← tracking`, `booking ← order → shipment`이고, `shipment → notification`은 도메인 이벤트로 연결한다. 역방향 참조는 금지한다.

- MVP에서는 사용자 1명이 화주 1곳을 나타낸다. 모든 애그리거트의 `shipperId`는 `users.id`다.
- 시각은 모두 UTC(`Instant`, `TIMESTAMPTZ`)로 저장한다. 날짜만 의미 있는 출항 예정일(ETD)은 `DATE`로 저장한다.

## 3. 견적(Quote)

### 입력
- POL, POD: UN/LOCODE (`KRPUS`, `USLAX` 등). `port` 마스터에 있어야 하며 서로 달라야 한다.
- 운송 모드
  - `FCL`: `[{containerType, quantity}]`. 타입은 `20GP`, `40GP`, `40HC`이고 수량은 1 이상이다. 여러 타입을 섞어 요청할 수 있다.
  - `LCL`: `cbm > 0`, `weightKg > 0`
- 희망 ETD: 견적일 다음 날 이후

### 운임 계산
1. ETD 날짜에 유효한(`validFrom ≤ ETD ≤ validTo`) RateCard를 POL·POD·모드·컨테이너 타입으로 찾는다. 요청한 타입 중 하나라도 운임이 없으면 견적을 발행하지 않는다(`422 RATE_NOT_FOUND`).
2. 적용할 부대비용(Surcharge)을 고른다. 조건은 모드, 컨테이너 타입(null이면 전체 적용), 항구·구간(ORIGIN이면 POL, DESTINATION이면 POD, 둘 다 null이면 모든 항구에 적용), ETD 유효기간이다.
3. 견적 라인을 만든다. 금액은 `단가 × 수량`이고, 수량은 basis에 따라 정한다.

| basis | 수량 |
|-------|------|
| `PER_CONTAINER` | 해당 타입 컨테이너 수 |
| `PER_WM` (LCL) | Revenue Ton = `max(cbm, weightKg / 1000)`, 최소 1, 소수 셋째 자리 올림 |
| `PER_BL` | 1 (컨테이너 타입 수와 무관하게 견적당 한 번) |

- 같은 조건의 RateCard가 기간이 겹쳐 여러 건이면 `validFrom`이 가장 늦은 것을 쓴다.
- 라인 순서: 컨테이너 타입별(요청 순서)로 해상운임 → 출발지 → 공통 → 도착지 부대비용, 마지막에 B/L당 비용.
- API 응답의 금액은 통화 소수 자릿수에 맞춘 문자열이다(`"9210.00"`, `"620000"`).

- 라인 금액은 통화의 소수 자릿수(USD 2, KRW 0)에 맞춰 HALF_UP으로 반올림한다.
- 통화는 라인별로 보존한다. 합계는 통화별로 따로 표시하고 환산하지 않는다([ADR-0004](adr/0004-rate-card-and-currency.md)).
- 예상 운송일수(`transitDays`)는 견적에 사용한 RateCard 중 가장 긴 값을 저장한다. 여러 컨테이너 타입을 견적에 담더라도 선적의 최초 ETA는 하나다.

### 유효기간
`validUntil`은 발행 시각에서 7일 뒤와, 견적에 사용한 RateCard 중 가장 이른 `validTo`의 다음 날 00:00 UTC 중 빠른 시각이다. `validUntil`은 수락 가능 구간의 끝이며 해당 시각부터 만료다.

### 불변식
- 발행한 견적의 운송 조건·금액·통화·비용 항목과 유효기간은 고정한다. 수락은 상태와 `acceptedAt`을 갱신한다. 부킹은 견적을 참조하며 참조 중인 견적과 비용 라인은 보존한다.
- 상태는 `ISSUED`, `ACCEPTED`만 저장한다. 미수락 견적의 만료 여부는 조회와 수락 시 `status = ISSUED && now ≥ validUntil`로 판정한다.

### 상태 전이

| 현재 | 커맨드 | 주체 | 조건 | 결과 |
|------|--------|------|------|------|
| ISSUED | 수락 | 견적 소유 화주 | `now < validUntil` | `ACCEPTED`, `acceptedAt` 기록, 같은 트랜잭션에서 Booking(`PENDING`) 생성 |
| ISSUED(만료) | 수락 | 견적 소유 화주 | `now ≥ validUntil` | `409 QUOTE_EXPIRED`, 변경 없음 |
| ACCEPTED | 수락 | 견적 소유 화주 | - | 기존 Booking 반환(200), 변경 없음 |
| any | 수락 | 다른 화주 | - | `404` (존재 여부를 노출하지 않음) |

동시 수락 요청은 `booking.quote_id` 유일 제약과 Quote의 `@Version`으로 보호한다. 해당 유일 제약 또는 낙관적 락 충돌이 나면 실패한 트랜잭션을 롤백한 뒤 새 트랜잭션에서 소유권과 최신 견적·부킹을 조회해 위 표를 적용한다. 동시 수락 두 건이 같은 부킹 ID를 받고 DB에 부킹 한 건만 남는지 검증한다.

## 4. 부킹(Booking)

| 현재 | 커맨드 | 주체 | 조건 | 결과 |
|------|--------|------|------|------|
| PENDING | 승인 | 운영자 | - | `APPROVED`, `decidedBy/At` 기록, 같은 트랜잭션에서 Shipment(`BOOKED`) 생성 |
| PENDING | 거절 | 운영자 | 사유 필수 | `REJECTED`, 사유·`decidedBy/At` 기록(종료 상태) |
| APPROVED | 승인 | 운영자 | - | 기존 Shipment 반환(200), 변경 없음 |
| APPROVED | 거절 | 운영자 | - | `409 BOOKING_ALREADY_DECIDED` |
| REJECTED | 승인/거절 | 운영자 | - | `409 BOOKING_ALREADY_DECIDED` |

- 승인 트랜잭션의 범위: Booking 상태 변경, Shipment 생성(`shipment.booking_id` 유일), Outbox에 `SHIPMENT_BOOKED` 기록. 셋 중 하나라도 실패하면 전부 롤백한다.
- 동시 승인·거절은 Booking의 `@Version`과 `shipment.booking_id` 유일 제약으로 보호한다. 해당 제약 또는 낙관적 락 충돌이 나면 실패한 트랜잭션을 롤백한 뒤 새 트랜잭션에서 최신 부킹·선적을 조회해 위 표를 적용한다.
- 화주가 직접 부킹을 취소하는 기능은 범위 밖이다.

## 5. 선적(Shipment)

### 생성 시 값
| 필드 | 값 |
|------|----|
| `carrierBookingRef` | 승인 시 발급하는 선사 참조 키. Kafka 파티션 키로 쓴다([ADR-0002](adr/0002-carrier-booking-ref.md)) |
| `pol`, `pod`, `plannedEtd` | 견적에서 복사(불변) |
| `originalEta` | `plannedEtd 00:00 UTC + transitDays`. 지연 판정의 기준이며 불변 |
| `latestEta` | 처음에는 `originalEta`. 이후 `ETA_UPDATED` 이벤트로 갱신 |
| `latestEtaAsOf`, `positionAsOf` | 처음에는 `null`. 각각 첫 유효 ETA·위치 보고의 `occurredAt`부터 기록 |
| `delayed` | `false` |
| `docCutoffAt`, `cargoCutoffAt` | `null`. 운영자가 입력 |
| 마일스톤 6단계 | 부킹 승인(완료), 공급사 출고, 선적항 반입, 출항(예정 = `plannedEtd` 00:00 UTC), 도착(예정 = `originalEta`), 인도. 이력 3행(SYSTEM) |

### 마일스톤 ([milestone-tracking/plan.md](milestone-tracking/plan.md))
- 단계마다 `originalPlannedAt`(기준선, 불변) · `plannedAt`(현재 예정) · `actualAt`(실제)을 둔다. 순서는 강제하지 않는다.
- 모든 변경은 `Shipment`의 `plan` · `recordActual` · `undoActual` · `changeCutoffs`를 지나고, 출처(`SYSTEM`/`MANUAL`/`CARRIER`)와 함께 `shipment_milestone_change`에 추가만 한다.
- 상태 동기화: 변경 후 `status = 도착 실제 있음 ? ARRIVED : 출항 실제 있음 ? DEPARTED : BOOKED`. 수기 입력 단계에서는 출항 되돌리기로 `DEPARTED → BOOKED`가 될 수 있다(가장 뒤 완료 단계 + MANUAL 기록만).
- 도착 예정 변경은 `latestEta`·`latestEtaAsOf`를 함께 바꾸고 `delayed`를 다시 판정한다.

### 상태 다이어그램

```mermaid
stateDiagram-v2
    [*] --> BOOKED: 부킹 승인
    BOOKED --> DEPARTED: VESSEL_DEPARTED
    BOOKED --> ARRIVED: VESSEL_ARRIVED (역순 도착)
    DEPARTED --> ARRIVED: VESSEL_ARRIVED
    BOOKED --> CANCELLED: 운영자 취소
    DEPARTED --> BOOKED: 운영자 출항 되돌리기(MANUAL 기록만)
    ARRIVED --> [*]
    CANCELLED --> [*]
```

`DELAYED`는 상태가 아니라 `delayed` 플래그다. `BOOKED`와 `DEPARTED` 상태에서만 `true`가 될 수 있다.

### 상태 전이표

선사 이벤트의 처리 결과는 세 가지다.
- `APPLIED`: 상태·ETA·위치 중 하나를 갱신한다. 위치 보고는 타임라인에서 제외한다.
- `TIMELINE_ONLY`: 상태는 그대로 두고 타임라인에만 추가한다.
- `IGNORED`: 처리 기록만 남기고 타임라인에 추가하지 않는다.

| 현재 | 트리거 | 주체 | 조건 | 결과 |
|------|--------|------|------|------|
| BOOKED | `VESSEL_DEPARTED` | 선사 | `portCode = pol` | `DEPARTED` · APPLIED |
| BOOKED | `VESSEL_ARRIVED` | 선사 | `portCode = pod` | `ARRIVED`, `delayed=false` · APPLIED |
| DEPARTED | `VESSEL_ARRIVED` | 선사 | `portCode = pod` | `ARRIVED`, `delayed=false` · APPLIED |
| DEPARTED | `VESSEL_DEPARTED` | 선사 | 다른 eventId의 중복 보고 | 상태 유지 · TIMELINE_ONLY |
| ARRIVED | `VESSEL_DEPARTED` | 선사 | 늦게 도착한 과거 이벤트 | 상태 유지 · TIMELINE_ONLY |
| ARRIVED | `VESSEL_ARRIVED` | 선사 | 다른 eventId의 중복 보고 | 변경 없음 · IGNORED |
| BOOKED, DEPARTED | `ETA_UPDATED` | 선사 | `latestEtaAsOf`가 비어 있거나 `occurredAt > latestEtaAsOf` | `latestEta`·`latestEtaAsOf` 갱신, 지연 재판정 · APPLIED |
| BOOKED, DEPARTED | `ETA_UPDATED` | 선사 | `occurredAt ≤ latestEtaAsOf` (오래된 ETA) | ETA 유지 · TIMELINE_ONLY |
| ARRIVED | `ETA_UPDATED` | 선사 | - | 변경 없음 · TIMELINE_ONLY |
| BOOKED, DEPARTED, ARRIVED | `POSITION_REPORTED` | 선사 | `positionAsOf`가 비어 있거나 `occurredAt > positionAsOf` | 최신 위치와 `positionAsOf` 갱신 · APPLIED |
| BOOKED, DEPARTED, ARRIVED | `POSITION_REPORTED` | 선사 | `occurredAt ≤ positionAsOf` | 변경 없음 · IGNORED |
| BOOKED | 취소 | 운영자 | - | `CANCELLED`, `delayed=false`, Outbox에 `SHIPMENT_CANCELLED` 기록 |
| DEPARTED, ARRIVED | 취소 | 운영자 | - | `409 SHIPMENT_NOT_CANCELLABLE` |
| CANCELLED | 모든 선사 이벤트 | 선사 | 계약 검증 통과 | 변경 없음 · IGNORED |
| any | 포트 불일치 등 계약 위반 | 선사 | - | 처리하지 않고 DLQ로 보냄([event-contracts.md](event-contracts.md#5-실패-처리와-dlq)) |

### 지연 판정
- `delayed = status ∈ {BOOKED, DEPARTED} && latestEta > originalEta + 24h`
- 단계 지연 `OVERDUE`(저장 안 함, 조회 시 계산): 실제 없음 && 뒤 단계 실제 없음 && `now > plannedAt + 24h`. 취소된 선적은 제외
- 늦은 완료 `late`(계산): `actualAt > originalPlannedAt + 24h`
- 예정일을 늦추거나 늦은 완료를 기록하면 지연 사유(`DelayReason`)가 필요하다
  - 24h 기준값은 설정(`portlite.delay-threshold`)으로 바꿀 수 있다.
  - 기준과 정확히 같으면 정상이고, 기준을 초과하면 지연이다. 두 경곗값을 테스트한다.
- `false → true`가 되면 `ShipmentDelayDetected`를 발행한다. notification 모듈이 이를 받아 화주 알림을 만든다.
- `true → false`가 되면 `ShipmentDelayCleared`를 발행한다. 원인은 ETA 회복, 도착, 취소 중 하나다.
- 상태와 최신 ETA는 과거 이벤트로 되돌아가지 않는다. ETA 변경 이력은 타임라인에서 확인한다.

### 동시성
- 같은 선적의 선사 이벤트는 한 파티션에서 Kafka에 기록된 순서로 처리된다. 발생 시각의 순서는 앞의 전이표와 최신성 규칙으로 처리한다.
- 운영자 취소와 이벤트 처리가 겹치면 Shipment의 `@Version`으로 충돌을 감지한다. 이벤트 처리 쪽은 재시도 대상 예외로 다시 처리한다.
- 마일스톤 명령과 운영자 취소는 선적 행을 `findForUpdate`로 잠그고 처리한다. 출항 기록과 취소가 겹치면 먼저 잠근 쪽만 성공한다.

## 6. 권한

| 리소스 | 화주(SHIPPER) | 운영자(OPERATOR) |
|--------|---------------|------------------|
| 견적 | 본인 것만 생성·조회·수락 | 조회 |
| 부킹 | 본인 것만 조회 | 전체 조회, 승인·거절 |
| 선적·타임라인 | 본인 것만 조회 | 전체 조회, 취소 |
| 마일스톤·마감·변경 이력 | 본인 것만 조회 | 전체 조회, 예정·실제 입력, 되돌리기, 마감 변경 |
| 발주 | 본인 것만 등록·조회·출고 확정·취소 | 조회 |
| 품목 배정 | 본인 부킹만 조회·변경 | 전체 조회·변경(부킹 화주의 발주 품목만) |
| 알림 | 본인 것만 | - |
| 운임표 | - | 조회(관리 화면은 범위 밖, 시드 데이터로 초기화) |

소유권은 서비스 계층에서 `shipperId = 로그인 사용자`로 검증한다. 다른 화주의 리소스는 `404`로 응답한다.

## 7. ERD

```mermaid
erDiagram
    users ||--o{ quote : requests
    port ||--o{ rate_card : "pol/pod"
    quote ||--|{ quote_line : has
    quote ||--o{ quote_container : "FCL cargo"
    quote ||--o| booking : "accepted as"
    booking ||--o| shipment : "approved as"
    users ||--o{ purchase_order : orders
    purchase_order ||--|{ po_line : has
    po_line ||--o{ po_allocation : "allocated to"
    booking ||--o{ po_allocation : carries
    shipment ||--o{ carrier_event : receives
    shipment ||--|{ shipment_milestone : "6단계"
    shipment ||--o{ shipment_milestone_change : "변경 이력"
    shipment ||--o{ notification : triggers
    users ||--o{ notification : receives

    users {
        bigint id PK
        varchar email UK
        varchar password_hash
        varchar role "SHIPPER|OPERATOR"
        varchar company_name
    }
    port {
        char5 code PK "UN/LOCODE"
        varchar name
        char2 country
        numeric latitude
        numeric longitude
    }
    rate_card {
        bigint id PK
        char5 pol FK
        char5 pod FK
        varchar mode "FCL|LCL"
        varchar container_type "LCL이면 null"
        varchar basis
        numeric amount
        char3 currency
        int transit_days
        date valid_from
        date valid_to
    }
    surcharge {
        bigint id PK
        varchar code "THC|BAF|CFS|DOC"
        varchar mode
        varchar container_type "null=전체"
        char5 port_code "null=전 항구"
        varchar side "ORIGIN|DESTINATION|null"
        varchar basis
        numeric amount
        char3 currency
        date valid_from
        date valid_to
    }
    quote {
        bigint id PK
        bigint shipper_id FK
        char5 pol
        char5 pod
        varchar mode
        numeric cbm "LCL"
        numeric weight_kg "LCL"
        date etd
        int transit_days
        timestamptz valid_until
        varchar status "ISSUED|ACCEPTED"
        timestamptz accepted_at
        bigint version
    }
    quote_container {
        bigint quote_id PK,FK
        int seq PK "요청 순서"
        varchar container_type "견적 내 유일"
        int quantity
    }
    quote_line {
        bigint quote_id PK,FK
        int line_no PK
        varchar code
        varchar container_type "컨테이너 단위 라인만"
        varchar basis
        numeric unit_amount
        numeric quantity
        char3 currency
        numeric amount
    }
    booking {
        bigint id PK
        varchar booking_no UK
        bigint quote_id FK,UK
        bigint shipper_id FK
        varchar status "PENDING|APPROVED|REJECTED"
        bigint decided_by FK
        timestamptz decided_at
        varchar reject_reason
        bigint version
    }
    shipment {
        bigint id PK
        varchar shipment_no UK
        bigint booking_id FK,UK
        bigint shipper_id FK
        varchar carrier_booking_ref UK
        char5 pol
        char5 pod
        date planned_etd
        timestamptz original_eta
        timestamptz latest_eta
        timestamptz latest_eta_as_of
        varchar status
        boolean delayed
        numeric last_latitude
        numeric last_longitude
        timestamptz position_as_of
        timestamptz doc_cutoff_at
        timestamptz cargo_cutoff_at
        bigint version
    }
    shipment_milestone {
        bigint id PK
        bigint shipment_id FK "shipment_id+code 유일"
        varchar code "BOOKING_CONFIRMED..DELIVERY"
        timestamptz original_planned_at "기준선"
        timestamptz planned_at
        timestamptz actual_at
        varchar updated_source "SYSTEM|MANUAL|CARRIER"
        bigint updated_by FK
        varchar reason_code
    }
    shipment_milestone_change {
        bigint id PK
        bigint shipment_id FK
        varchar subject "단계 코드|DOC_CUTOFF|CARGO_CUTOFF"
        varchar change_type "PLAN|ACTUAL|UNDO"
        timestamptz before_at
        timestamptz after_at
        varchar reason_code
        varchar source
        bigint changed_by FK
        timestamptz changed_at
    }
    carrier_event {
        uuid event_id PK
        bigint shipment_id FK "참조 키 불일치 시 DLQ로 가므로 not null"
        varchar event_type
        timestamptz occurred_at
        timestamptz received_at
        varchar outcome "APPLIED|TIMELINE_ONLY|IGNORED"
        jsonb payload
    }
    notification {
        bigint id PK
        bigint user_id FK
        bigint shipment_id FK
        varchar type "DELAY_DETECTED|DELAY_CLEARED"
        varchar message
        timestamptz created_at
        timestamptz read_at
    }
    outbox_event {
        uuid id PK "= messageId"
        bigint seq UK "발행 순서"
        varchar topic
        varchar message_key
        jsonb payload
        timestamptz created_at
        timestamptz published_at
    }
```

- 타임라인 조회 조건: `carrier_event`에서 `outcome <> 'IGNORED'`이고 `event_type <> 'POSITION_REPORTED'`인 이벤트를 `occurred_at, received_at` 순으로 정렬한다.
- `carrier_event.event_id`의 PK가 멱등 처리 기록을 겸한다.
- `document` 테이블(P2)은 M4에서 추가한다.
- 번호 체계
  - 사람이 읽는 번호: `booking_no` `BK-000001`, `shipment_no` `SH-000001`
  - 선사 참조 키: `carrier_booking_ref` `PLC0000001`
  - 모두 DB 시퀀스로 발급한다.
