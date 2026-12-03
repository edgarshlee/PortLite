# 화물 마일스톤 추적·지연 감지: 계획

- 작성일: 2026-12-03
- 기능 번호: 02 (01은 [발주 → 부킹 → 선적 연결](../po-booking-shipment/plan.md))
- API 명세: [api.md](api.md)
- 면접용 요약: [../../기능설명-마일스톤.md](../../기능설명-마일스톤.md)
- 역할(오너 결정 2026-12-03): Claude가 백엔드(B)와 프론트(F)를 **별도 세션·별도 워크트리에서 동시에** 만든다. Codex는 리뷰를 맡는다.

## 1. 목표와 범위

선적 하나에 **6단계 마일스톤**을 두고 단계마다 **예정일과 실제일**을 기록한다. 예정일이 지났는데 완료 기록이 없으면 **지연**으로 표시하고, 예정일을 늦추거나 늦게 완료했으면 **지연 사유**를 받는다. 모든 변경은 **누가·언제·무엇을** 바꿨는지 이력으로 남는다.

D v2 디자인([DESIGN.md](../design/mockups/d2/DESIGN.md) 7장, [allocation.html](../design/mockups/d2/allocation.html))에서 데이터가 없어 숨긴 아래 항목을 실제 데이터로 채우는 것이 완료 기준이다.

| 화면 요소 | 데이터 출처 |
|-----------|-------------|
| 6단계 마일스톤(부킹 승인 → 공급사 출고 → 선적항 반입 → 출항 → 도착 → 인도) | `shipment_milestone` |
| ETD/ETA 예정 vs 실제, 최초 계획 대비 변경 | 출항·도착 마일스톤의 `originalPlannedAt` / `plannedAt` / `actualAt` |
| 서류 마감·반입 마감 상자 | `shipment.doc_cutoff_at`, `shipment.cargo_cutoff_at` |
| 변경 이력 | `shipment_milestone_change` |

### 입력 주체: 지금은 운영자 수기 입력, 선사 연동은 같은 입구로

- 이번에는 **운영자(포워더)가 화면에서 입력**한다. 실무에서도 선사 EDI/API가 없는 구간(공급사 출고, 내륙 인도)은 포워더가 이메일·전화로 받아 손으로 넣는다.
- 모든 변경은 `Shipment` 애그리거트의 메서드 하나(`plan`, `recordActual`, `undoActual`)를 거치고 **`source`(SYSTEM / MANUAL / CARRIER)** 를 함께 남긴다.
- M3에서 Kafka 선사 이벤트를 붙일 때는 tracking 모듈이 같은 메서드를 `source=CARRIER`로 부른다(10장 매핑표). 그래서 지금 만드는 규칙(상태 동기화·지연 판정·이력)을 다시 만들 필요가 없다.

### 범위 밖 (이번에 하지 않음)
| 항목 | 이유 |
|------|------|
| Kafka 선사 이벤트 수신(tracking 모듈) | M3. 이번에는 입력 입구와 `source`만 열어 둔다 |
| 지연 알림(notification 모듈, 이메일·푸시) | 지연은 조회 시 계산해 화면에 표시만 한다 |
| 화주·공급사의 마일스톤 입력 | 역할이 늘어난다. 화주는 조회만([열린 질문 2](#12-열린-질문)) |
| 발주 출고일(`cargoReadyDate`) → 공급사 출고 예정일 자동 채움 | 모듈 의존이 생긴다(shipment가 order를 알아야 함). 화면에서 참고값으로만 보여준다([열린 질문 3](#12-열린-질문)) |
| 서류(B/L·인보이스) 제출 여부와 서류 마감 연결 | 문서 모듈(M4) 없음. 마감 시각만 보여준다 |
| 서류 마감 후 배정 잠금 | 배정 잠금 기준은 지금처럼 "출항"([열린 질문 5](#12-열린-질문)) |
| 단계 추가·삭제(환적항 등 사용자 정의 단계) | 6단계 고정 |
| 지도·위치 | 기존 계획대로 M3 |

## 2. 도메인 모델

```mermaid
erDiagram
    shipment ||--|{ shipment_milestone : "6단계(고정)"
    shipment ||--o{ shipment_milestone_change : "변경 이력"
    users ||--o{ shipment_milestone_change : "변경자(수기 입력 시)"
```

| 개념 | 테이블 | 핵심 필드 | 설명 |
|------|--------|-----------|------|
| 마일스톤 | `shipment_milestone` | `shipment_id`, `code`, `original_planned_at`, `planned_at`, `actual_at` + 마지막 변경 요약 | 선적 생성 시 6행을 한 번에 만든다. 현재 값만 갖는다 |
| 마감 | `shipment` 컬럼 | `doc_cutoff_at`, `cargo_cutoff_at` | 단계가 아니라 "이 시각까지 하라"는 기한. 완료 개념이 없어 마일스톤과 분리 |
| 변경 이력 | `shipment_milestone_change` | `subject`, `change_type`, `before_at`, `after_at`, `reason_code`, `note`, `source`, `changed_by(_role)`, `changed_at` | 추가만 한다(수정·삭제 없음). "누가 언제 무엇을 바꿨나"의 유일한 출처 |

### 6단계 (`MilestoneCode`, 순서 = enum 선언 순서)

| # | code | 화면 이름 | 처음 예정일 | 실제일 입력 | 선적 상태와의 관계 |
|---|------|-----------|-------------|-------------|--------------------|
| 1 | `BOOKING_CONFIRMED` | 부킹 승인 | 승인 시각 | 승인 시 자동(SYSTEM). 수정 불가 | - |
| 2 | `CARGO_READY` | 공급사 출고 | 없음(운영자가 입력) | 운영자 | - |
| 3 | `GATE_IN` | 선적항 반입 | 없음 | 운영자 | - |
| 4 | `DEPARTURE` | 출항(ETD/ATD) | `plannedEtd` 00:00 UTC | 운영자(향후 선사) | 실제일이 생기면 `DEPARTED` |
| 5 | `ARRIVAL` | 도착(ETA/ATA) | `originalEta` | 운영자(향후 선사) | 실제일이 생기면 `ARRIVED` |
| 6 | `DELIVERY` | 인도 | 없음 | 운영자 | - (상태는 `ARRIVED`에서 끝난다. 기존 규칙 유지) |

### 시각 세 개를 두는 이유
| 필드 | 뜻 | 바뀌는가 |
|------|----|----------|
| `originalPlannedAt` | 처음 잡힌 예정일(기준선, baseline) | 처음 값이 들어갈 때 한 번만 정해지고 이후 고정 |
| `plannedAt` | 지금 유효한 예정일 | 운영자가 바꿀 수 있다(사유 필요할 수 있음) |
| `actualAt` | 실제로 일어난 시각 | 기록·정정·되돌리기 |

"계획을 바꿔서 지연을 숨기지 못하게" 기준선을 따로 남긴다. 완료 지연(`late`)은 기준선과 비교하고, 미완료 지연(`OVERDUE`)은 현재 예정일과 비교한다(4장).

### 기존 선적 필드와의 관계 (중복 없이 동기화)
| 기존 필드 | 이번 이후 |
|-----------|-----------|
| `shipment.planned_etd` | 그대로(견적의 희망 ETD, 불변). `DEPARTURE.originalPlannedAt`의 출처 |
| `shipment.original_eta` | 그대로(불변). `ARRIVAL.originalPlannedAt`과 같다 |
| `shipment.latest_eta` | **`ARRIVAL.plannedAt`과 항상 같다.** 같은 애그리거트 메서드에서 함께 바꾼다. 목록 정렬·기존 응답 호환용으로 남긴다 |
| `shipment.latest_eta_as_of` | 수기로 ETA를 바꾸면 변경 시각(`now`)을 넣는다. M3 선사 이벤트의 최신성 비교(ADR-0003)와 같은 필드를 쓰기 위해서다 |
| `shipment.status` | 출항·도착 실제일에서 계산해 넣는다(3장 상태 동기화) |
| `shipment.delayed` | 기존 ETA 지연 규칙 그대로(4장 ①). ETA가 바뀌거나 상태가 바뀔 때 다시 계산한다 |

## 3. 단계 규칙

### 순서 강제: 하지 않는다
- 실제일은 **어느 단계든 먼저 기록할 수 있다.** 예: 반입 기록이 빠진 채 출항을 기록해도 된다.
- 이유: 실무 데이터는 빠지고 늦게 온다. 선사 이벤트도 역순으로 온다(ADR-0003에서 "도착이 출항보다 먼저 와도 반영"으로 이미 정함). 순서를 강제하면 "반입 기록이 없어서 출항을 못 넣는" 일이 생기고, 운영자는 가짜 반입 시각을 넣게 된다.
- 대신 **뒤 단계가 완료됐는데 비어 있는 앞 단계는 `SKIPPED`**(기록 없음)로 보여준다. 지연 경고 대상에서 빠진다.

### 입력 검증
| 규칙 | 위반 시 |
|------|---------|
| 취소된 선적은 아무것도 바꿀 수 없다 | `409 SHIPMENT_CANCELLED` |
| `BOOKING_CONFIRMED`는 예정·실제 모두 바꿀 수 없다(시스템 기록) | `409 MILESTONE_NOT_EDITABLE` |
| 실제일은 미래일 수 없다(`actualAt > now`) | `422 ACTUAL_IN_FUTURE` |
| 완료된 단계(실제일 있음)의 예정일은 바꿀 수 없다 | `409 MILESTONE_ALREADY_DONE` |
| 예정일을 **현재 예정일보다 늦추면** 사유 필수 | `422 DELAY_REASON_REQUIRED` |
| 실제일이 **기준선 + 기준값(24h)** 을 넘으면 사유 필수 | `422 DELAY_REASON_REQUIRED` |
| 사유가 `OTHER`면 메모 필수 | `422 DELAY_REASON_REQUIRED` |
| 예정일을 처음 넣을 때(`plannedAt`이 비어 있음)·앞당길 때 | 사유 없이 허용 |

같은 값을 다시 보내면(예정일·실제일이 지금과 같음) **변경 없음**으로 200을 돌려주고 이력도 남기지 않는다(멱등).

### 상태 동기화 (출항·도착 ↔ 선적 상태)
변경 후 항상 아래 한 줄로 상태를 다시 계산한다. `CANCELLED`는 대상이 아니다(취소된 선적은 변경 자체가 막힌다).

```
status = ARRIVAL.actualAt 있음   → ARRIVED
       : DEPARTURE.actualAt 있음 → DEPARTED
       : BOOKED
```

- 출항 기록 → `DEPARTED` → 기존 배정 잠금 규칙(출항 후 `ALLOCATION_LOCKED`)이 자동으로 걸린다. 배정 코드는 바꾸지 않는다.
- 도착 기록 → `ARRIVED`, `delayed=false`(기존 규칙).
- 출항 기록 없이 도착 기록 → `ARRIVED`(기존 "역순 도착" 전이와 같다).

### 되돌리기(실제일 취소)
| 조건 | 이유 |
|------|------|
| 실제일이 있는 단계 중 **가장 뒤 단계만** 되돌릴 수 있다 | 스택처럼 되감는다. 중간을 빼면 "출항 없이 도착"을 수기로 만드는 셈이 된다 |
| 그 단계의 마지막 변경 `source`가 `MANUAL`일 때만 | 선사가 보낸 사실(CARRIER)과 시스템 기록(SYSTEM)은 사람이 지우지 않는다. 선적 상태는 선사 이벤트로 역행하지 않는다는 ADR-0003과 맞춘다 |
| 메모(왜 되돌리는지) 필수 | 이력에 남긴다 |

위반 시 `409 MILESTONE_UNDO_NOT_ALLOWED`. 되돌린 뒤 상태는 위 한 줄로 다시 계산한다(예: 출항을 되돌리면 `BOOKED`로 돌아가고 배정을 다시 바꿀 수 있다).
**오입력 정정**은 되돌리기 없이 실제일을 다른 시각으로 다시 기록하면 된다(어느 단계든, 이력에 이전·이후 값이 남는다).

## 4. 지연 판정

기준값은 하나다: `portlite.delay-threshold`(기본 `24h`, `application.yml`에 추가). 기존 domain-model 5장의 ETA 지연 기준과 같은 설정이다.

| # | 이름 | 조건 | 저장 | 의미 |
|---|------|------|------|------|
| ① | 선적 ETA 지연 `delayed` | `status ∈ {BOOKED, DEPARTED}` && `ARRIVAL.plannedAt > ARRIVAL.originalPlannedAt + 기준값` | 저장(기존 컬럼) | "도착이 처음 약속보다 하루 넘게 밀렸다". 기존 규칙 그대로 |
| ② | 단계 미완료 지연 `OVERDUE` | `actualAt` 없음 && `plannedAt` 있음 && `now > plannedAt + 기준값` && 뒤 단계에 실제일 없음 | 계산(조회 시) | "예정일이 하루 넘게 지났는데 완료 기록이 없다" → 운영자가 확인할 일 |
| ③ | 늦은 완료 `late` | `actualAt > originalPlannedAt + 기준값` | 계산 | "끝났지만 처음 계획보다 늦었다" → 성과(정시율) |

- ②는 **현재 예정일**, ③은 **기준선**과 비교한다. ②는 "지금 챙겨야 할 일"이라 이미 늦추기로 합의한 예정일로 판단하고, ③은 "약속을 지켰나"라서 바뀌기 전 약속으로 판단한다.
- 경계: 정확히 `기준값`만큼 지난 것은 정상, 넘으면 지연(기존 ETA 규칙과 같은 방향). 경곗값 두 개를 테스트한다.
- ②를 저장하지 않는 이유: 시간이 흐르기만 해도 바뀌는 값이라 저장하려면 스케줄러가 필요하다. 조회 시 계산하면 스케줄러가 없고 항상 정확하다. 견적 `EXPIRED`를 저장하지 않는 것과 같은 방식이다.
  - shortcut: 지연 선적만 골라 조회하는 API·알림이 필요해지면(M3 notification) 그때 스케줄러로 `OVERDUE`를 감지해 이벤트로 발행한다.
- 날짜 예정일을 00:00 UTC로 저장해도 ②는 "예정일 다음 날이 다 지나기 전"까지는 지연이 아니다(기준값 24h가 하루 여유 역할).

### 단계 상태 `state` (응답 필드, 백엔드가 계산)
| state | 조건(위에서부터 먼저 맞는 것) |
|-------|-----------------------------|
| `DONE` | `actualAt` 있음(늦었으면 `late=true`) |
| `SKIPPED` | 뒤 단계 중 하나라도 `actualAt` 있음 |
| `OVERDUE` | ② 조건, 단 취소된 선적은 제외 |
| `UPCOMING` | 그 밖(예정일 없음 포함) |

화면의 `data-state`(done / next / todo / late)는 프론트가 이 값으로 정한다: `DONE`→done, `OVERDUE`→late, 완료되지 않은 첫 단계→next, 나머지→todo, `SKIPPED`→todo + "기록 없음".

### 지연 사유 코드 (`DelayReason`)
| code | 화면 문구 | 흔한 단계 |
|------|-----------|-----------|
| `SUPPLIER_DELAY` | 공급사 출고 지연 | 공급사 출고 |
| `DOCUMENTATION` | 서류 미비 | 반입·출항 |
| `CUSTOMS` | 통관 지연 | 반입·인도 |
| `PORT_CONGESTION` | 항만 혼잡 | 출항·도착 |
| `VESSEL_SCHEDULE` | 선사 스케줄 변경(블랭크 세일링 포함) | 출항·도착 |
| `WEATHER` | 기상 악화 | 출항·도착 |
| `OTHER` | 기타(메모 필수) | 전체 |

`PORT_CONGESTION`은 event-contracts.md의 `ETA_UPDATED.reason` 예시와 같은 값이라 M3에서 그대로 받을 수 있다.

## 5. 권한

| 작업 | 화주(SHIPPER) | 운영자(OPERATOR) |
|------|---------------|------------------|
| 마일스톤·마감·이력 조회 | 본인 선적만(다른 화주는 `404 SHIPMENT_NOT_FOUND`) | 전체 |
| 예정일 변경·실제일 기록·되돌리기·마감 변경 | `403` | 전체 |

- 역할 검사는 기존처럼 컨트롤러 `@PreAuthorize("hasRole('OPERATOR')")`, 소유권은 서비스에서 `CurrentUser.canView`.
- 화주는 조회만 한다. 대신 이력에 "운영자가 12-04 10:12 변경 · 항만 혼잡"처럼 근거가 보인다.

## 6. 동시성

| 겹치는 작업 | 위험 | 방어 |
|-------------|------|------|
| 운영자 둘이 같은 선적 마일스톤을 동시에 변경 | 이력 순서와 현재 값 불일치 | 모든 명령이 선적 행을 `findForUpdate`(비관적 락)로 잠근 뒤 처리 |
| 출항 기록 ↔ 선적 취소 | 취소된 선적이 `DEPARTED`가 됨 | 같은 선적 행 잠금. 먼저 잡은 쪽 결과를 보고 뒤쪽이 `409`(취소 후 기록 → `SHIPMENT_CANCELLED`, 출항 후 취소 → 기존 `SHIPMENT_NOT_CANCELLABLE`) |
| 출항 기록 ↔ 배정 변경 | 출항한 선적의 배정이 바뀜 | 배정 변경은 이미 `lockByBookingId`로 같은 선적 행을 잠근다. 잠금 순서는 기존과 같이 부킹 → 선적 → PO, 마일스톤 명령은 선적 하나만 잠그므로 교착 없음 |
| 조회 중 쓰기 커밋 | 선적 행과 마일스톤을 따로 SELECT해 상태(`DEPARTED`)와 단계(`ARRIVAL DONE`)가 어긋남 | 조회 트랜잭션을 `REPEATABLE READ`로 열어 한 스냅샷에서 읽는다 |

명령은 잠금을 잡은 **뒤** 현재 시각을 읽는다(잠금 순서 = `latestEtaAsOf`·이력 시각 순서).
기존 선적 취소·배정과 같은 "행 잠금 후 처리" 방식이다. `@Version`은 그대로 두며, 잠금 덕분에 충돌이 나지 않는다.

## 7. 모듈 구조와 기존 코드 변경점

새 모듈을 만들지 않고 **shipment 모듈 안에** 둔다. 마일스톤은 선적 애그리거트의 일부다: 출항·도착 실제일이 곧 선적 상태이고, ETA가 곧 `latest_eta`라서 한 트랜잭션·한 잠금 안에서 함께 바뀌어야 한다. 다른 모듈로 빼면 상태 동기화에 이벤트가 필요해진다.

### 신규 (`com.portlite.shipment`)
| 파일 | 내용 |
|------|------|
| `MilestoneCode` (public enum) | 2장 6단계. 선언 순서가 단계 순서 |
| `DelayReason` (public enum) | 4장 사유 코드 |
| `ChangeSource` (public enum) | `SYSTEM, MANUAL, CARRIER` |
| `ShipmentMilestone` (엔티티) | 대리 키 `id` + 유일(`shipment_id`, `code`). `PoLine`처럼 `Shipment`가 cascade로 저장한다. 현재 값 + 마지막 변경 요약 |
| `MilestoneChange` (엔티티) | 이력 한 행 |
| `MilestoneChangeRepository` | `findByShipmentIdOrderByIdDesc` |
| `MilestoneState` | 4장 `state`/`late` 계산. **순수 함수**(`now`, 기준값을 인자로 받는다) → 단위 테스트 |
| `MilestoneService` | 예정 변경·실제 기록·되돌리기·마감 변경·이력 조회. 잠금 → 애그리거트 메서드 → 이력 저장 |
| `MilestoneController` | api.md 3~7장 엔드포인트 |
| `DelayProperties` | `@ConfigurationProperties("portlite")`의 `delayThreshold`(Duration, 기본 24h). 기존 `JwtProperties` 방식 |

### 기존 코드 변경
| 파일 | 변경 |
|------|------|
| `Shipment.java` | `@OneToMany(cascade = PERSIST)`로 `milestones`(6개, `PurchaseOrder.lines`와 같은 방식), `docCutoffAt`, `cargoCutoffAt` 추가. `book()`에서 6행 생성(2장 표). 도메인 메서드 `plan(code, at, reason, note, actor)`, `recordActual(...)`, `undoActual(...)`, `changeCutoffs(...)`가 3장 검증·상태 동기화·`latestEta`·`delayed` 재계산을 하고 **만들어야 할 이력 행 목록을 돌려준다**(변경 없으면 빈 목록) |
| `Shipment.cancel()` | 변경 없음 |
| `ShipmentService.ShipmentResponse` | `docCutoffAt`, `cargoCutoffAt`, `milestones`(6개) 필드 추가. 목록·상세·취소 응답 모두 같은 형식(api.md 2장) |
| `ShipmentService.list/get` | 마일스톤을 함께 읽는다. `hibernate.default_batch_fetch_size: 100`이 이미 있어 N+1 없이 IN 조회 |
| `ShipmentApi.createFor` | 변경 없음(`Shipment.book()`이 6행을 만들고 cascade로 저장) |
| `application.yml` | `portlite.delay-threshold: 24h` |
| `docs/domain-model.md` | 5장에 마일스톤·지연 판정 ②③ 추가, 6장 권한 표에 "마일스톤 입력: 운영자", 7장 ERD 두 테이블 |

이벤트 발행은 추가하지 않는다. 출항 후 배정 잠금은 선적 상태를 직접 읽는 기존 코드로 충분하고, 알림은 범위 밖이다.

### 이력 행에 담는 값 (애그리거트가 만든다)
| change_type | before_at / after_at | 언제 |
|-------------|----------------------|------|
| `PLAN` | 이전 / 새 `plannedAt` | 예정일 변경(처음 입력 포함). 마감 변경도 `PLAN`(subject가 `DOC_CUTOFF` / `CARGO_CUTOFF`) |
| `ACTUAL` | 이전(정정이면 값 있음) / 새 `actualAt` | 실제일 기록·정정 |
| `UNDO` | 이전 `actualAt` / null | 되돌리기 |

선적 생성 시 `BOOKING_CONFIRMED`의 `ACTUAL`(SYSTEM)과 `DEPARTURE`·`ARRIVAL`의 처음 `PLAN`(SYSTEM) 이력 3행을 함께 남긴다. 그래야 이력만 봐도 "처음 계획이 언제 어디서 왔는지" 보인다.

## 8. DB 마이그레이션

`V10__create_shipment_milestone.sql` 한 파일.

```sql
ALTER TABLE shipment
    ADD COLUMN doc_cutoff_at   TIMESTAMPTZ,
    ADD COLUMN cargo_cutoff_at TIMESTAMPTZ;

CREATE TABLE shipment_milestone (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipment_id         BIGINT      NOT NULL REFERENCES shipment (id),
    code                VARCHAR(20) NOT NULL CHECK (code IN ('BOOKING_CONFIRMED', 'CARGO_READY', 'GATE_IN',
                                                             'DEPARTURE', 'ARRIVAL', 'DELIVERY')),
    -- 처음 들어간 예정일(기준선). 한 번 정해지면 바뀌지 않는다
    original_planned_at TIMESTAMPTZ,
    planned_at          TIMESTAMPTZ,
    actual_at           TIMESTAMPTZ,
    -- 마지막 변경 요약(화면 표시용). 전체 기록은 shipment_milestone_change
    updated_source      VARCHAR(10) CHECK (updated_source IN ('SYSTEM', 'MANUAL', 'CARRIER')),
    updated_by          BIGINT      REFERENCES users (id),
    updated_by_role     VARCHAR(10) CHECK (updated_by_role IN ('SHIPPER', 'OPERATOR')),
    updated_at          TIMESTAMPTZ,
    reason_code         VARCHAR(20),
    note                VARCHAR(500),
    UNIQUE (shipment_id, code),
    CHECK ((original_planned_at IS NULL) = (planned_at IS NULL)),
    -- 수기 입력이면 입력자가 있다
    CHECK (updated_source IS DISTINCT FROM 'MANUAL' OR updated_by IS NOT NULL)
);

CREATE TABLE shipment_milestone_change (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipment_id     BIGINT       NOT NULL REFERENCES shipment (id),
    -- 마일스톤 코드 또는 마감(DOC_CUTOFF, CARGO_CUTOFF)
    subject         VARCHAR(20)  NOT NULL,
    change_type     VARCHAR(10)  NOT NULL CHECK (change_type IN ('PLAN', 'ACTUAL', 'UNDO')),
    before_at       TIMESTAMPTZ,
    after_at        TIMESTAMPTZ,
    reason_code     VARCHAR(20),
    note            VARCHAR(500),
    source          VARCHAR(10)  NOT NULL CHECK (source IN ('SYSTEM', 'MANUAL', 'CARRIER')),
    changed_by      BIGINT       REFERENCES users (id),
    changed_by_role VARCHAR(10)  CHECK (changed_by_role IN ('SHIPPER', 'OPERATOR')),
    changed_at      TIMESTAMPTZ  NOT NULL,
    CHECK (source <> 'MANUAL' OR changed_by IS NOT NULL)
);
CREATE INDEX shipment_milestone_change_idx ON shipment_milestone_change (shipment_id, id DESC);
```

**기존 선적 채우기(backfill)** — 같은 파일 끝에서 기존 `shipment` 행마다 6행을 넣는다.

| code | planned / original_planned | actual | source |
|------|----------------------------|--------|--------|
| `BOOKING_CONFIRMED` | `created_at` | `created_at` | SYSTEM |
| `DEPARTURE` | `planned_etd` 00:00 UTC | 상태가 `DEPARTED`·`ARRIVED`면 `planned_etd` 00:00 UTC, 아니면 null | SYSTEM |
| `ARRIVAL` | planned=`latest_eta`, original=`original_eta` | 상태가 `ARRIVED`면 `latest_eta`, 아니면 null | SYSTEM |
| 나머지 3개 | null | null | null |

- 기존 출항·도착 선적은 실제일을 모르므로 예정일로 채운다(SYSTEM이라 되돌리기 불가). 기존 데이터는 테스트·데모 데이터뿐이다.
- 이력은 backfill하지 않는다.

## 9. 작업 분할

### 공유 타입 파일 (계약)
- 위치: **`frontend/src/milestones.ts`**(신규) + `frontend/src/api.ts`의 `Shipment` 인터페이스 필드 추가. 내용은 [api.md 8장](api.md#8-공유-타입).
- 백엔드 세션이 `feature/02-milestone-tracking`에 **가장 먼저** 커밋·push하고, 프론트 세션은 이 브랜치를 주기적으로 받아 쓴다. 백엔드 DTO 필드 이름·타입은 이 파일과 1:1로 맞춘다.
- 계약(api.md, 공유 타입)을 바꾸면 **같은 커밋에서 둘 다** 바꾸고 커밋 메시지에 `[계약 변경]`을 적는다.

### 백엔드 (Claude 백엔드 세션)
테스트 관례는 기존과 같다: `@SpringBootTest` + MockMvc + Testcontainers(PostgreSQL), 메서드명은 한국어 문장, 동시성은 `CountDownLatch` + `ExecutorService`(`AllocationConcurrencyTests` 참고). 선적 준비는 `shipment` 테스트 패키지에 `ShipmentTestSupport`(견적 → 부킹 → 운영자 승인 → 선적 id)를 `OrderTestSupport`처럼 만든다.

| # | 작업 | 완료 기준(테스트) |
|---|------|-------------------|
| B1 | V10 마이그레이션(backfill 포함), `MilestoneCode`·`ChangeSource`·`DelayReason`, 엔티티 2개, `Shipment.book()`에서 6행 + 이력 3행 생성, `ShipmentResponse`에 `milestones`·마감 추가, `DelayProperties` | `MilestoneApiTests`: 승인 직후 `GET /api/shipments/{id}`에 6단계, 부킹 승인 `DONE`, 출항·도착 예정일 = ETD·ETA, 나머지 `UPCOMING`. 기존 테스트 전부 통과 |
| B2 | `MilestoneState` 순수 계산 | `MilestoneStateTests`(단위): `DONE`/`late` 경계(기준선+24h 정확히 → false, +1초 → true), `OVERDUE` 경계, 뒤 단계 완료 시 `SKIPPED`, 예정일 없으면 `UPCOMING` |
| B3 | 예정 변경 `POST …/plan`, 실제 기록 `POST …/actual`, 상태 동기화, `latestEta`·`delayed` 재계산, 이력 저장 | 출항 기록 → `DEPARTED`, 이후 배정 `PUT` → `409 ALLOCATION_LOCKED`; 도착만 기록 → `ARRIVED`(출항 `SKIPPED`); ETA를 25h 늦춤 + 사유 → `delayed=true`, 24h → false; 사유 없이 늦춤 → `422 DELAY_REASON_REQUIRED`; `OTHER` 메모 없음 → 422; 미래 실제일 → `422 ACTUAL_IN_FUTURE`; 완료 단계 예정 변경 → `409 MILESTONE_ALREADY_DONE`; `BOOKING_CONFIRMED` 변경 → `409 MILESTONE_NOT_EDITABLE`; 같은 값 재전송 → 200 + 이력 증가 없음; 취소된 선적 → `409 SHIPMENT_CANCELLED` |
| B4 | 되돌리기 `POST …/undo`, 마감 `PUT …/cutoffs`, 이력 `GET …/milestone-changes` | 출항 되돌리기 → `BOOKED`, 배정 다시 가능; 가장 뒤가 아닌 단계 되돌리기 → `409 MILESTONE_UNDO_NOT_ALLOWED`; SYSTEM 기록 되돌리기 → 409; 메모 없음 → 400; 마감 변경 이력 2행(서류·반입); 이력 최신순, `changedByRole=OPERATOR` |
| B5 | 권한 | 화주 본인 선적 조회 200, 다른 화주 `404 SHIPMENT_NOT_FOUND`, 화주가 변경 API 호출 `403` |
| B6 | 동시성 | 같은 선적에 출항 기록과 취소를 동시 실행 → 결과가 (`DEPARTED` + 취소 409) 또는 (`CANCELLED` + 기록 409) 둘 중 하나, 이력과 상태가 일치 |
| B7 | `domain-model.md` 갱신 + 지연 데모 시드(13장) | `ModularityTests` 포함 전체 테스트 통과 |

### 프론트엔드 (Claude 프론트 세션)
| # | 작업 | 완료 기준 |
|---|------|-----------|
| F0 | `milestones.ts` 생성, `api.ts`의 `Shipment`에 필드 추가 | 백엔드 세션이 **B1보다 먼저** 커밋·push. DTO를 맞출 기준 |
| F1 | 순수 함수 `milestoneView()`(state → `data-state`, 다음 단계, 남은/지난 일수, 마감 임박 48h) + mock 응답(api.md 9장) | `milestones.test.ts`(vitest) |
| F2 | `Milestones` 컴포넌트를 4단계(상태 기반) → **6단계(데이터 기반)** 로 확장. 선적 목록·개요·부킹 카드에 적용. 지연 배지 = `delayed` 또는 `OVERDUE` 단계 있음 | 목록에서 ETD/ETA 예정 vs 실제, 변경 시 "최초 MM-DD" 표시 |
| F3 | 부킹 배정 화면 운송 맥락 열: 마감 상자(서류·반입, 남은 일수), 세로 마일스톤(예정/실제/지연/사유), DESIGN.md 7장 순서 | 선적 없는 `PENDING` 부킹은 기존처럼 ETD만 |
| F4 | 선적 상세 `/shipments/:id`(신규): 마일스톤 표 + 변경 이력. 운영자에게만 "예정 변경 / 실제 기록 / 되돌리기 / 마감 변경" 폼(사유 select, `OTHER`면 메모 필수) | 화주는 읽기 전용. 422·409는 `detail` 그대로 표시 |
| F5 | mock → 실제 API 전환, `ApiError.code` 분기 | B4 완료 후. 화면 캡처를 PR에 첨부 |

`STATUS_LABELS`와 별도로 단계 이름·사유 문구는 `milestones.ts`의 `MILESTONE_LABELS`, `DELAY_REASON_LABELS`에 둔다(F0).

## 10. M3 선사 연동 때 붙일 매핑 (지금은 구현하지 않음)

| 선사 이벤트 | 부를 메서드 | 비고 |
|-------------|-------------|------|
| `VESSEL_DEPARTED` | `recordActual(DEPARTURE, occurredAt, CARRIER)` | 상태 전이는 이번 상태 동기화가 대신한다 |
| `VESSEL_ARRIVED` | `recordActual(ARRIVAL, occurredAt, CARRIER)` | |
| `ETA_UPDATED` | `plan(ARRIVAL, newEta, reason, CARRIER)` | ADR-0003 최신성 비교(`latestEtaAsOf`)를 먼저 통과해야 한다. 선사 값은 사유 필수 검증에서 제외(사유가 없을 수 있음) |
| `POSITION_REPORTED` | 해당 없음 | 마일스톤 아님 |

ADR-0003의 `carrier_event` 타임라인과 이번 `shipment_milestone_change`는 역할이 다르다: 전자는 "선사가 보낸 원본 기록(멱등 키)", 후자는 "현재 값이 왜 이렇게 바뀌었나". 선사 이벤트가 값을 바꾸면 둘 다 남는다.

## 11. 작업 순서

```mermaid
flowchart LR
    A[plan.md + api.md 확정] --> F0[F0 milestones.ts]
    F0 --> F1[F1 mock·계산] --> F2[F2~F4 화면]
    F0 --> B1[B1 테이블·생성] --> B2[B2 판정] --> B3[B3 예정·실제] --> B4[B4 되돌리기·마감·이력] --> B5[B5 권한] --> B6[B6 동시성] --> B7[B7 문서]
    F2 --> F5[F5 실연동]
    B4 --> F5
```

1. 오너가 이 문서·api.md·열린 질문을 확정한다.
2. 백엔드 세션이 F0(계약 파일)을 먼저 커밋·push한다. 이후 백엔드·프론트 세션 병렬.
3. 백엔드 세션은 B1 → B7 순서로, 단계마다 테스트 통과 후 커밋·push. 계약을 바꾸면 api.md와 공유 타입을 한 커밋에서 함께 바꾸고 `[계약 변경]`을 적는다.
4. 프론트 세션은 mock으로 F1~F4, B4 완료 후 F5. 프론트 화면 파일은 프론트 세션만 고친다.
5. Codex가 두 세션의 PR을 리뷰한다.

## 12. 열린 질문

오너가 정한다. 답이 없으면 **기본값**으로 진행한다.

| # | 질문 | 기본값 |
|---|------|--------|
| 1 | 실제일 입력에 순서를 강제할까?(앞 단계가 없으면 뒤 단계 거부) | **강제 안 함.** 빈 앞 단계는 `SKIPPED`로 표시 |
| 2 | 화주(공급사 대행)도 "공급사 출고" 실제일을 넣게 할까? 01번 기능에서 발주 출고 확정은 화주가 한다 | **안 함.** 마일스톤 입력은 운영자만 |
| 3 | 공급사 출고 예정일을 배정된 발주의 `cargoReadyDate`로 자동 채울까? | **안 함.** 화면에 발주 출고일을 참고값으로 보여주고 운영자가 입력(모듈 의존 방향 유지) |
| 4 | 지연 기준값 24h를 단계별로 다르게 둘까?(예: 출고 48h, 출항 12h) | **하나(24h).** 기존 ETA 기준과 같은 설정 |
| 5 | 서류 마감이 지나면 배정을 잠글까? | **잠그지 않음.** 잠금은 지금처럼 출항 기준, 마감은 경고만 |
| 6 | 예정일 입력 단위: 날짜만 / 날짜+시각 | **날짜+시각(UTC 저장).** 마감이 시각 단위라 같은 형식으로 맞춘다. 화면 표 `MM-DD`, 상세 `YYYY-MM-DD HH:mm` |
| 7 | M3에서 선사 값과 수기 값이 충돌하면? | **선사 값이 덮고 이력에 둘 다 남긴다.** M3에서 확정 |
| 8 | 데모 시드로 "지연된 선적" 예시를 넣을까? | ~~넣지 않음~~ → **오너 결정: 넣는다.** 면접 시연에서 ETA 지연·단계 `OVERDUE`·늦은 완료가 바로 보이게 한다(13장) |

1~7번은 기본값으로 확정(오너 2026-12-03).

## 13. 지연 데모 시드 (열린 질문 8 결정)

`V11__seed_demo_delayed_shipments.sql`. `shipper1`의 견적·부킹(승인)·선적 2건을 만들고 마일스톤·이력을 채운다. 시각은 **마이그레이션 실행 시각(`now()`) 기준 상대값**이라 새 DB로 띄우면 언제 시연해도 같은 모습이다. 테스트는 이 시드에 의존하지 않는다(V9와 같다).

| 선적 | 상태 | 보이는 것 |
|------|------|-----------|
| 1. 부산 → LA(40GP×1), 출항 전 | `BOOKED`, `delayed=true` | 공급사 출고 예정 −5일 → −3일(`SUPPLIER_DELAY`), 실제 없음 → **`OVERDUE`**. 출항 예정 +3일. 도착 예정 +17일 → +20일(`PORT_CONGESTION`) → **ETA 지연**. 서류 마감 +1일, 반입 마감 +2일(임박). 이력 8행 |
| 2. 부산 → 로테르담(40HC×2), 늦게 출항 | `DEPARTED` | 공급사 출고·반입 정시 완료. 출항 예정 −7일, 실제는 2일 6시간 30분 뒤(`VESSEL_SCHEDULE`) → 출항 **`DONE` + `late`**(운영자 기록이라 되돌리기 가능). 배정 잠금. 이력 10행 |

- 이력: 생성 시 SYSTEM 3행 + 운영자(MANUAL) 변경마다 1행.
- 새 DB에서 가장 먼저 만든 선적 두 건(`SH-000001`, `SH-000002`)이다. `DemoSeedTests`가 세 가지 지연이 보이는지 확인한다.
- 발주 배정은 넣지 않았다(배정 화면에서 직접 시연).
- 시간이 많이 지나면(예: 3일 뒤) 선적 1의 출항 예정도 `OVERDUE`가 된다. 시연 직전에 DB를 새로 띄우면 처음 모습으로 돌아간다.
- shortcut: 데모 데이터가 모든 환경에 생성됨(V2·V9와 같음), 운영 배포 시 프로파일별 location으로 분리.
