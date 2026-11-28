# 발주(PO) → 부킹 → 선적 연결: 계획

- 작성일: 2026-11-28
- API 명세: [api.md](api.md)
- 면접용 요약: [../../기능설명.md](../../기능설명.md)

## 1. 목표와 범위

화주(바이어)가 공급사에 낸 **발주(PO)를 품목(라인) 단위로 등록**하고, 공급사 **출고 확정**(cargo ready) 후 **라인별 수량을 부킹에 배정**한다.
배정 규칙 하나로 아래 두 경우를 함께 다룬다.

- **분할(split)**: PO 라인 하나를 여러 부킹(= 여러 선적)에 나눠 싣는다.
- **통합(consolidation)**: 여러 PO의 라인을 한 부킹(= 한 선적)에 싣는다.

기존 `견적 → 부킹 → 선적` 흐름은 그대로 둔다. PO가 없는 부킹도 지금처럼 동작한다.

### 범위 밖 (이번에 하지 않음)
| 항목 | 이유 |
|------|------|
| 공급사(SUPPLIER) 로그인·역할 | 역할·권한 모델이 커진다. 출고 확정은 화주가 공급사를 대신해 입력한다([열린 질문 1](#9-열린-질문)) |
| PO 수정(라인 추가·수량 변경) | 배정과 얽히면 규칙이 늘어난다. 잘못 만든 PO는 취소 후 재등록 |
| 라인별 출고 확정 수량 | 출고 확정은 PO 단위 날짜 하나로 한다 |
| 배정 수량 ↔ 컨테이너/CBM 용량 검증 | 품목별 부피·중량 마스터가 없다 |
| PO 엑셀/EDI 업로드 | JSON API로만 등록 |
| 페이지네이션 | 기존 목록 API와 같은 shortcut |

## 2. 도메인 모델

```mermaid
erDiagram
    users ||--o{ purchase_order : "발주(화주)"
    purchase_order ||--|{ po_line : "품목"
    po_line ||--o{ po_allocation : "배정"
    booking ||--o{ po_allocation : "싣는 품목"
    booking ||--o| shipment : "승인 시 1:1"
```

| 개념 | 테이블 | 핵심 필드 | 설명 |
|------|--------|-----------|------|
| PO | `purchase_order` | `po_number`, `shipper_id`, `supplier_name`, `status`, `cargo_ready_date` | 화주 ERP의 발주번호를 그대로 쓴다. 화주별로 유일 |
| PO 라인 | `po_line` | `po_id`, `line_no`, `sku`, `description`, `quantity` | 발주 수량(정수, 개). 등록 후 바뀌지 않는다 |
| 배정 | `po_allocation` | `booking_id`, `po_line_id`, `quantity`, `allocated_by(_role)`, `allocated_at` | "이 부킹에 이 라인을 몇 개 싣는다". (부킹, 라인) 쌍마다 한 행. 마지막 저장자 기록 |
| 부킹·선적 | 기존 | - | 변경 없음 |

### 배정을 선적이 아니라 부킹에 거는 이유
- 부킹과 선적은 1:1이다(`shipment.booking_id` 유일). 부킹에 걸면 선적은 `booking_id`로 바로 따라온다.
- 화주는 **승인 전**(부킹 `PENDING`)에 무엇을 실을지 정해야 운영자가 보고 승인할 수 있다. 선적은 승인 후에야 생기므로 선적에 걸면 승인 전 배정이 불가능하다.
- 화면과 문서에서는 "선적에 실린 품목"으로 보여준다(부킹 → 선적 번호를 함께 표시).

### 수량 개념 (라인 기준)
| 이름 | 계산 | 저장 여부 |
|------|------|-----------|
| 발주 수량 `quantity` | 입력값 | 저장 |
| 배정 수량 `allocatedQuantity` | 이 라인의 `po_allocation.quantity` 합 | 계산 |
| 잔량 `remainingQuantity` | `quantity − allocatedQuantity` | 계산 |

배정 해제(부킹 거절·선적 취소)는 배정 행을 **삭제**하므로 남아 있는 행은 모두 유효하다. 합계에 상태 조건을 붙일 필요가 없다.

## 3. 상태 흐름

### PO 상태 (저장하는 값은 3개)

```mermaid
stateDiagram-v2
    [*] --> OPEN: 등록
    OPEN --> CARGO_READY: 출고 확정(날짜)
    CARGO_READY --> CARGO_READY: 출고일 변경
    OPEN --> CANCELLED: 취소
    CARGO_READY --> CANCELLED: 취소(배정 없을 때만)
    CANCELLED --> [*]
```

| 현재 | 커맨드 | 주체 | 조건 | 결과 |
|------|--------|------|------|------|
| - | 등록 | 화주 | 라인 1~50개, 수량 ≥ 1, 발주번호가 본인 PO와 중복 아님 | `OPEN` |
| OPEN, CARGO_READY | 출고 확정 | 화주(공급사 대행) | 날짜 필수 | `CARGO_READY`, `cargoReadyDate` 갱신 |
| CANCELLED | 출고 확정 | 화주 | - | `409 PO_CANCELLED` |
| OPEN, CARGO_READY | 취소 | 화주 | 배정 행이 없음 | `CANCELLED` |
| OPEN, CARGO_READY | 취소 | 화주 | 배정 행이 있음 | `409 PO_HAS_ALLOCATIONS` |
| CANCELLED | 취소 | 화주 | - | 200, 변경 없음(멱등) |

"부분 배정됨 / 전량 배정됨"은 상태로 저장하지 않고 라인 수량으로 계산해 보여준다. 견적의 `EXPIRED`를 저장하지 않고 계산하는 것과 같은 방식이다.

### 배정이 바뀔 수 있는 구간 (부킹·선적 상태 기준)

| 부킹 | 선적 | 배정 변경(`PUT`) | 비고 |
|------|------|------------------|------|
| PENDING | 없음 | 가능 | |
| APPROVED | BOOKED | 가능 | 출항 전 |
| APPROVED | DEPARTED, ARRIVED | `409 ALLOCATION_LOCKED` | 실린 사실로 고정 |
| APPROVED | CANCELLED | `409 ALLOCATION_LOCKED` | 취소 시 배정은 이미 해제됨 |
| REJECTED | - | `409 ALLOCATION_LOCKED` | 거절 시 배정은 이미 해제됨 |

API 응답의 `editable` 필드가 이 표의 결과다. 프론트는 이 값만 보고 편집 버튼을 켜고 끈다.

## 4. 비즈니스 규칙

1. **수량 상한**: 라인마다 `모든 부킹의 배정 합 ≤ 발주 수량`. 위반 시 `409 ALLOCATION_EXCEEDS_ORDER`.
2. **배정 대상**: **부킹 화주**의 PO 라인만(운영자가 바꿔도 같다 — 화주 A의 부킹에 화주 B의 품목은 못 싣는다), PO 상태가 `CARGO_READY`일 때만. 다른 화주의 라인은 존재하지 않는 것처럼 `422 PO_LINE_NOT_FOUND`(존재 여부 비노출). `OPEN`·`CANCELLED` PO의 라인은 `409 PO_NOT_CARGO_READY`.
3. **변경 주체**: 화주는 본인 부킹만, 운영자(포워더)는 모든 부킹의 배정을 바꿀 수 있다(실무에서 화주 요청을 받아 포워더가 고치는 일이 잦다). 화주가 다른 화주 부킹을 건드리면 `404 BOOKING_NOT_FOUND`(기존 규칙과 같음).
4. **교체 방식**: `PUT /api/bookings/{id}/allocations`는 그 부킹의 배정 전체를 요청 내용으로 바꾼다. 빈 배열이면 전부 해제. 같은 요청을 두 번 보내도 결과가 같다(멱등). 상한 계산에서 이 부킹의 기존 배정은 빼고 계산한다.
5. **통합 조건**: 같은 화주의 PO라면 여러 PO를 한 부킹에 섞을 수 있다. 공급사·발주번호가 달라도 된다.
6. **취소·거절 시 처리**
   - 부킹 거절 → 그 부킹의 배정 삭제(같은 트랜잭션). 잔량이 돌아와 다른 부킹에 다시 배정할 수 있다.
   - 선적 취소 → 그 선적의 부킹 배정 삭제(같은 트랜잭션).
   - PO 취소 → 배정이 하나라도 있으면 거부. 먼저 부킹에서 배정을 빼야 한다.
   - 출항 이후 → 배정 고정(변경·해제 불가).
7. **권한 요약**: 화주는 본인 PO·배정만 조회, 운영자는 전체 조회. PO 등록·출고 확정·취소는 화주만, 배정 변경은 화주(본인 부킹)와 운영자(전체).
8. **변경자 기록(최소)**: 배정 행에 `allocated_by`(사용자 id), `allocated_by_role`, `allocated_at`을 남긴다. `PUT`은 그 부킹의 행을 지우고 다시 넣으므로 의미는 "이 부킹 배정을 마지막으로 저장한 사람·시각"이다. 응답의 `updatedBy`·`updatedByRole`·`updatedAt`으로 화면에 "운영자가 11/28 변경"처럼 보여준다. 변경 이력(누가 언제 무엇을 바꿨는지 전부)은 남기지 않는다.

### 동시성
| 겹치는 작업 | 위험 | 방어 |
|-------------|------|------|
| 두 부킹이 같은 라인에 동시 배정 (잔량 100에 60 + 60) | 합계 120 | 관련 PO 행을 `SELECT … FOR UPDATE`(id 오름차순, 교착 방지)로 잠근 뒤 합계 재계산 |
| 배정 변경 ↔ 부킹 거절·승인 | 거절된 부킹에 배정이 남음 | 배정 변경이 부킹 행을 먼저 `FOR UPDATE`로 잠근다. 거절·승인의 UPDATE는 이 잠금을 기다린다 |
| 배정 변경 ↔ 선적 취소 | 취소된 선적에 배정이 남음 | 배정 변경이 선적 행도 잠근다. 취소는 이미 `findForUpdate`로 같은 행을 잠근다 |
| 배정 변경 ↔ PO 취소 | 취소된 PO에 배정이 남음 | 둘 다 PO 행을 잠근다 |

잠금 순서는 항상 `부킹 → 선적 → PO(id 오름차순)`이다. 행 수준 비관적 락을 쓰는 이유: 합계 제약은 DB CHECK로 표현할 수 없고, 충돌 시 재시도보다 기다렸다 처리하는 편이 결과를 설명하기 쉽다(기존 선적 취소도 같은 방식).

## 5. 모듈 구조와 기존 코드 변경점

새 모듈 `order`를 만든다. 의존 방향은 `order → booking`, `order → shipment`이고, **booking·shipment는 order를 모른다.**

```
quote ← booking → shipment
           ↑         ↑
           └─ order ─┘   (공개 API 조회·잠금 + 도메인 이벤트 수신)
```

기존 모듈이 order를 호출하지 않으므로 순환이 없고(`ModularityTests` 통과), 기존 부킹·선적 코드는 "이벤트를 하나 발행"하는 정도만 바뀐다.

### 신규 (order 모듈, `com.portlite.order`)
| 파일 | 내용 |
|------|------|
| `PurchaseOrder`, `PoLine`, `PoAllocation` | 엔티티. 상태 전이는 `PurchaseOrder` 안에(기존 `Booking` 방식) |
| `PurchaseOrderStatus` | `OPEN, CARGO_READY, CANCELLED` |
| `PurchaseOrderRepository`, `PoAllocationRepository` | PO `findForUpdate`(비관적 락), 라인별 배정 합 조회 |
| `PurchaseOrderService`, `AllocationService` | 등록·출고 확정·취소 / 배정 교체·조회 |
| `PurchaseOrderController` | `/api/purchase-orders/**`, `/api/bookings/{id}/allocations`(URL은 부킹 하위지만 order 모듈이 담당) |
| `AllocationReleaser` | `BookingRejected`, `ShipmentCancelled` 수신 → 배정 삭제. `@EventListener`(동기, 같은 트랜잭션) |

### 기존 코드 변경
| 파일 | 변경 |
|------|------|
| `booking/BookingApi.java` (신규 공개 API) | `lockForAllocation(bookingId)`: 부킹 `FOR UPDATE` 조회 후 `BookingRef(id, bookingNo, shipperId, status)` 반환. `findByIds(ids)`: 표시용 일괄 조회. 둘 다 `Propagation.MANDATORY`/readOnly 규칙은 기존 `ShipmentApi`를 따른다 |
| `booking/BookingRepository.java` | `findForUpdate(id)` 추가(`ShipmentRepository`와 같은 형태) |
| `booking/BookingRejected.java` (신규 record) | `record BookingRejected(long bookingId)` |
| `booking/BookingService.reject` | 거절 후 `ApplicationEventPublisher.publishEvent(new BookingRejected(id))` 한 줄 |
| `shipment/ShipmentApi.java` | `lockByBookingId(bookingId)`: 선적 `FOR UPDATE` 조회 후 `Optional<ShipmentRef>` |
| `shipment/ShipmentRepository.java` | `findByBookingIdForUpdate(bookingId)` 추가 |
| `shipment/ShipmentCancelled.java` (신규 record) | `record ShipmentCancelled(long shipmentId, long bookingId)` |
| `shipment/ShipmentService.cancel` | 실제로 취소됐을 때(`cancel()`이 true) 이벤트 발행 한 줄 |
| `docs/domain-model.md` | 2장 모듈 표·의존 방향, 6장 권한, 7장 ERD에 order 추가 |

이벤트를 동기 `@EventListener`로 받는 이유: 거절·취소와 배정 해제가 **한 트랜잭션**이어야 한다. 비동기(`@ApplicationModuleListener`)로 하면 커밋 후 처리라 잠깐 "거절됐는데 잔량이 안 돌아온" 구간이 생기고 실패 처리도 필요하다.

## 6. DB 마이그레이션

`V8__create_purchase_order.sql` 한 파일.

```sql
CREATE TABLE purchase_order (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    po_number        VARCHAR(30)  NOT NULL,
    shipper_id       BIGINT       NOT NULL REFERENCES users (id),
    supplier_name    VARCHAR(100) NOT NULL,
    status           VARCHAR(12)  NOT NULL CHECK (status IN ('OPEN', 'CARGO_READY', 'CANCELLED')),
    cargo_ready_date DATE,
    created_at       TIMESTAMPTZ  NOT NULL,
    version          BIGINT       NOT NULL DEFAULT 0,
    -- 발주번호는 화주 ERP 번호라 화주별로만 유일
    UNIQUE (shipper_id, po_number),
    CHECK (status <> 'CARGO_READY' OR cargo_ready_date IS NOT NULL)
);
CREATE INDEX purchase_order_shipper_idx ON purchase_order (shipper_id, id DESC);

CREATE TABLE po_line (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    po_id       BIGINT       NOT NULL REFERENCES purchase_order (id),
    line_no     INT          NOT NULL,
    sku         VARCHAR(40)  NOT NULL,
    description VARCHAR(200) NOT NULL,
    quantity    INT          NOT NULL CHECK (quantity > 0),
    UNIQUE (po_id, line_no)
);

CREATE TABLE po_allocation (
    booking_id BIGINT NOT NULL REFERENCES booking (id),
    po_line_id BIGINT NOT NULL REFERENCES po_line (id),
    quantity   INT    NOT NULL CHECK (quantity > 0),
    -- 이 부킹 배정을 마지막으로 저장한 사람(PUT이 부킹 단위로 행을 다시 쓰므로 부킹 내 모든 행이 같다)
    allocated_by      BIGINT      NOT NULL REFERENCES users (id),
    allocated_by_role VARCHAR(10) NOT NULL CHECK (allocated_by_role IN ('SHIPPER', 'OPERATOR')),
    allocated_at      TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (booking_id, po_line_id)
);
-- 라인별 배정 합계 계산용
CREATE INDEX po_allocation_line_idx ON po_allocation (po_line_id);
```

- 기존 테이블은 바꾸지 않는다. PO 없는 기존 부킹 데이터는 그대로 유효하다.
- 시드: 데모 화주 `shipper1`에 PO 2건(라인 2~3개, 하나는 `CARGO_READY`)을 넣는 `V9__seed_demo_purchase_orders.sql`. 데모 시연용이며 테스트는 시드에 의존하지 않는다.

## 7. 작업 분할

### 공유 타입 파일 (계약)
- 위치: **`frontend/src/orders.ts`** — 이 기능의 TypeScript 타입만 둔다. 내용은 [api.md 7장](api.md#7-공유-타입-frontendsrcordersts)과 같다.
- **백엔드(Claude)만 수정한다.** 프론트가 바꿔야 할 부분이 있으면 백엔드에 요청한다. 기존 `ShipmentRef`, `BookingStatus`는 `api.ts`에서 import한다.

### 백엔드 (Claude)
| # | 작업 | 완료 기준 |
|---|------|-----------|
| B0 | `frontend/src/orders.ts` 생성(api.md 7장 그대로) | 프론트가 import 가능 |
| B1 | V8 마이그레이션, order 엔티티·리포지토리, PO 등록·조회·출고 확정·취소 API | `PurchaseOrderApiTests`: 등록·중복 번호 409·타 화주 404·출고 확정·취소 |
| B2 | `BookingApi`·`ShipmentApi` 잠금 메서드, 배정 교체·조회 API | `AllocationApiTests`: 분할(1라인→2부킹), 통합(2PO→1부킹), 초과 409, `OPEN` PO 409, 교체 멱등, 출항 후 409, 운영자 변경 200 + `updatedByRole=OPERATOR`, 운영자가 다른 화주 라인을 섞으면 422 |
| B3 | `BookingRejected`·`ShipmentCancelled` 이벤트와 배정 해제, PO 취소 차단 | 거절·취소 후 잔량 복귀, 배정 있는 PO 취소 409 |
| B4 | 동시성 테스트 | 잔량 100 라인에 60·60 동시 배정 → 하나 200, 하나 409, 합계 60. 배정 ↔ 거절 동시 실행 후 고아 배정 0건 |
| B5 | V9 데모 시드, `domain-model.md` 갱신 | `ModularityTests` 포함 전체 테스트 통과 |

선적 출항(`DEPARTED`)은 tracking 모듈(M3)이 아직 없으므로, "출항 후 409" 테스트는 `JdbcTemplate`로 선적 상태를 바꿔 준비한다.
테스트는 기존 방식을 따른다: `@SpringBootTest` + MockMvc + Testcontainers(PostgreSQL), 메서드명은 한국어 문장, 동시성은 `CountDownLatch` + `ExecutorService`(`BookingApiTests` 참고).

### 프론트엔드 (Codex)
| # | 작업 | 완료 기준 |
|---|------|-----------|
| F1 | `orders.ts` 타입 기반 mock 데이터·mock 응답 | api.md 예시 JSON으로 화면 렌더 |
| F2 | 화주: PO 목록(`/orders`), PO 등록(`/orders/new`, 라인 동적 추가) | 상태 배지, 라인별 발주/배정/잔량 표시 |
| F3 | 화주: PO 상세 — 출고 확정(날짜), 취소, 라인별 배정 내역(부킹·선적 번호, 상태) | 409 에러 메시지(`detail`) 표시 |
| F4 | 화주: 부킹 목록에서 "품목 배정" → 배정 편집 화면. `CARGO_READY` PO 라인 목록에서 수량 입력, 저장 시 PUT | `editable=false`면 읽기 전용, 잔량 초과 입력은 화면에서 먼저 막고 서버 409도 표시 |
| F5 | 운영자: PO 목록 조회(읽기 전용), 부킹 목록에서 F4와 같은 배정 편집 화면 사용 | 배정 가능 라인은 `GET /api/purchase-orders?status=CARGO_READY` 결과 중 **부킹의 `shipperId`와 같은 PO만** 보여준다. 변경자(`updatedByRole`) 표시 |
| F6 | mock → 실제 API 전환, `ApiError.code`로 분기 | B1~B3 완료 후 |

`STATUS_LABELS`(format.ts)에 `OPEN: 발주`, `CARGO_READY: 출고 확정`을 추가한다(`CANCELLED`는 기존 라벨 재사용).

## 8. 작업 순서

```mermaid
flowchart LR
    A[api.md + plan.md 확정] --> B0[B0 orders.ts]
    B0 --> F1[F1 mock] --> F2[F2~F5 화면]
    B0 --> B1[B1 PO API] --> B2[B2 배정 API] --> B3[B3 해제 이벤트] --> B4[B4 동시성] --> B5[B5 시드·문서]
    F2 --> F6[F6 실연동]
    B3 --> F6
```

1. 이 문서와 api.md를 오너가 확정한다(2026-11-28 완료).
2. B0으로 계약 파일을 먼저 커밋한다. 이후 백엔드·프론트는 병렬.
3. 백엔드 B1 → B5 순서. 단계마다 테스트 통과 후 커밋.
4. 프론트는 mock으로 F1~F5, B3 완료 후 F6 실연동.
5. 계약 변경이 필요하면 api.md와 `orders.ts`를 백엔드가 같은 커밋에서 바꾼다.

## 9. 열린 질문

2026-11-28 오너 확정. 2번만 기본값에서 바꿨다.

| # | 질문 | 결정 |
|---|------|--------|
| 1 | 공급사(SUPPLIER) 역할을 만들어 공급사가 직접 출고 확정하게 할까? | 만들지 않음. 화주가 대행 입력 |
| 2 | 운영자(포워더)도 배정을 바꿀 수 있어야 할까? 실무에서는 포워더가 혼재를 짜기도 한다 | **변경: 운영자도 배정 변경 가능.** 변경자·역할·시각만 최소 기록(4장 8번) |
| 3 | PO에 출발·도착항을 넣고 부킹 구간과 일치하는지 검증할까? | 넣지 않음 |
| 4 | 배정 해제 시 행을 삭제할까, 이력으로 남길까? | 삭제(배정은 계획이므로) |
| 5 | 출고 확정을 PO 단위 날짜 하나로 할까, 라인별 준비 수량까지 받을까? | PO 단위 날짜 |
