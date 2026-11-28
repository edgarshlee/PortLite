# 발주(PO) → 부킹 → 선적 연결: API 명세

- 계획·규칙: [plan.md](plan.md)
- 공유 타입: [`frontend/src/orders.ts`](#7-공유-타입-frontendsrcordersts) — **백엔드만 수정**

## 1. 공통

| 항목 | 규칙 |
|------|------|
| 인증 | 기존과 같다. `Authorization: Bearer <accessToken>` (`/api/auth/login`으로 발급) |
| 형식 | 요청·응답 모두 `application/json` |
| 시각 | UTC ISO-8601 (`2026-11-28T03:00:00Z`) |
| 날짜 | `YYYY-MM-DD` (`cargoReadyDate`) |
| 수량 | 정수(개). 문자열 아님 |
| 정렬 | 목록은 `id` 내림차순(최신 먼저), 라인은 `lineNo` 오름차순 |
| 소유권 | 화주는 본인 것만 보인다. 다른 화주의 리소스는 `404`(존재 여부 비노출) |
| 페이지 | 없음(기존 목록 API와 같음) |

### 엔드포인트 요약

| 메서드 | 경로 | 역할 | 설명 |
|--------|------|------|------|
| POST | `/api/purchase-orders` | SHIPPER | PO 등록 |
| GET | `/api/purchase-orders?status=` | 둘 다 | PO 목록(라인·배정 포함) |
| GET | `/api/purchase-orders/{id}` | 둘 다 | PO 상세 |
| POST | `/api/purchase-orders/{id}/cargo-ready` | SHIPPER | 출고 확정 / 출고일 변경 |
| POST | `/api/purchase-orders/{id}/cancel` | SHIPPER | PO 취소 |
| GET | `/api/bookings/{id}/allocations` | 둘 다 | 부킹에 배정된 품목 |
| PUT | `/api/bookings/{id}/allocations` | 둘 다 | 부킹 배정 전체 교체(화주는 본인 부킹, 운영자는 전체) |

부킹 거절(`POST /api/bookings/{id}/reject`)과 선적 취소(`POST /api/shipments/{id}/cancel`)는 기존 API 그대로이며, 성공하면 **그 부킹의 배정이 자동 해제**된다. 응답 형식은 바뀌지 않는다.

## 2. 에러 형식

기존과 같은 RFC 9457 ProblemDetail. 도메인 오류에는 `code`가 있다. 프론트는 `code`로 분기하고 `detail`을 그대로 보여준다(`toApiError`가 이미 이렇게 처리).

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "배정 수량이 발주 잔량을 넘습니다: PO-2026-0012 라인 1 (발주 100, 다른 부킹 배정 60, 요청 60)",
  "instance": "/api/bookings/7/allocations",
  "code": "ALLOCATION_EXCEEDS_ORDER"
}
```

입력 형식 오류(필수값 누락, 길이 초과 등 Bean Validation)는 `code` 없이 `400`이다.

```json
{ "type": "about:blank", "title": "Bad Request", "status": 400, "detail": "Invalid request content.", "instance": "/api/purchase-orders" }
```

### 에러 코드

| HTTP | code | 언제 |
|------|------|------|
| 400 | (없음) | 입력 형식 오류 |
| 400 | `DUPLICATE_PO_LINE` | 배정 요청에 같은 `poLineId`가 두 번 |
| 401 | (없음) | 토큰 없음·만료 |
| 403 | (없음) | 역할 불일치(예: 운영자가 PO 등록·출고 확정·취소) |
| 404 | `PO_NOT_FOUND` | PO 없음 또는 다른 화주의 PO |
| 404 | `BOOKING_NOT_FOUND` | 부킹 없음 또는 다른 화주의 부킹 |
| 409 | `PO_NUMBER_DUPLICATE` | 본인 PO 중 같은 발주번호가 이미 있음 |
| 409 | `PO_CANCELLED` | 취소된 PO에 출고 확정 |
| 409 | `PO_HAS_ALLOCATIONS` | 배정이 남아 있는 PO를 취소 |
| 409 | `PO_NOT_CARGO_READY` | 출고 확정 전(`OPEN`) 또는 취소된 PO의 라인을 배정 |
| 409 | `ALLOCATION_EXCEEDS_ORDER` | 배정 합계가 발주 수량을 넘음 |
| 409 | `ALLOCATION_LOCKED` | 부킹이 거절됐거나 선적이 출항·도착·취소됨 |
| 422 | `PO_LINE_NOT_FOUND` | 요청한 `poLineId`가 없거나 다른 화주의 라인 |

## 3. PO 등록

`POST /api/purchase-orders` · SHIPPER

### 요청
```json
{
  "poNumber": "PO-2026-0012",
  "supplierName": "Shenzhen Bright Electronics",
  "lines": [
    { "sku": "LED-40W", "description": "LED 패널 40W", "quantity": 100 },
    { "sku": "DRV-01", "description": "LED 드라이버", "quantity": 300 }
  ]
}
```

| 필드 | 규칙 |
|------|------|
| `poNumber` | 필수, 공백 제거 후 1~30자. 본인 PO 중 유일 |
| `supplierName` | 필수, 1~100자 |
| `lines` | 1~50개. 순서대로 `lineNo` 1, 2, …를 서버가 부여 |
| `lines[].sku` | 필수, 1~40자 |
| `lines[].description` | 필수, 1~200자 |
| `lines[].quantity` | 1 ~ 1,000,000 |

### 응답 `201 Created`
본문은 [PO 응답](#po-응답-형식)과 같다. 새 PO는 `status: "OPEN"`, 모든 라인 `allocatedQuantity: 0`.

### 에러
`400`, `403`, `409 PO_NUMBER_DUPLICATE`

## 4. PO 조회

### 목록 `GET /api/purchase-orders`

| 쿼리 | 설명 |
|------|------|
| `status` (선택) | `OPEN` \| `CARGO_READY` \| `CANCELLED` |

화주는 본인 PO, 운영자는 전체. 응답은 `PurchaseOrder[]`(아래 형식, 라인·배정 포함). 배정 편집 화면은 `?status=CARGO_READY`로 배정 가능한 라인을 가져온다.

### 상세 `GET /api/purchase-orders/{id}`
응답 `200` `PurchaseOrder`. 에러 `404 PO_NOT_FOUND`.

### PO 응답 형식

분할 예시: 라인 1(100개)을 부킹 2건에 60 + 30으로 나눠 실었고 10개가 남았다.

```json
{
  "id": 12,
  "poNumber": "PO-2026-0012",
  "shipperId": 1,
  "supplierName": "Shenzhen Bright Electronics",
  "status": "CARGO_READY",
  "cargoReadyDate": "2026-12-05",
  "createdAt": "2026-11-28T03:00:00Z",
  "lines": [
    {
      "id": 31,
      "lineNo": 1,
      "sku": "LED-40W",
      "description": "LED 패널 40W",
      "quantity": 100,
      "allocatedQuantity": 90,
      "remainingQuantity": 10,
      "allocations": [
        {
          "bookingId": 7,
          "bookingNo": "BK-000007",
          "bookingStatus": "APPROVED",
          "shipment": { "id": 5, "shipmentNo": "SH-000005", "carrierBookingRef": "PLC0000005", "status": "BOOKED" },
          "quantity": 60
        },
        {
          "bookingId": 9,
          "bookingNo": "BK-000009",
          "bookingStatus": "PENDING",
          "shipment": null,
          "quantity": 30
        }
      ]
    },
    {
      "id": 32,
      "lineNo": 2,
      "sku": "DRV-01",
      "description": "LED 드라이버",
      "quantity": 300,
      "allocatedQuantity": 0,
      "remainingQuantity": 300,
      "allocations": []
    }
  ]
}
```

| 필드 | 설명 |
|------|------|
| `status` | 저장된 상태. "부분/전량 배정"은 라인 수량으로 화면에서 판단 |
| `cargoReadyDate` | `OPEN`이면 `null` |
| `allocatedQuantity` | 이 라인의 배정 합(계산값) |
| `remainingQuantity` | `quantity − allocatedQuantity` |
| `allocations[]` | 이 라인이 실린 부킹들. `bookingId` 오름차순 |
| `allocations[].shipment` | 부킹이 승인돼 선적이 있으면 기존 `ShipmentRef`, 아니면 `null` |

## 5. PO 상태 변경

### 출고 확정 `POST /api/purchase-orders/{id}/cargo-ready` · SHIPPER

공급사가 알려준 출고 가능일을 화주가 입력한다. `OPEN`이면 `CARGO_READY`가 되고, 이미 `CARGO_READY`면 날짜만 바뀐다.

```json
{ "cargoReadyDate": "2026-12-05" }
```

- 응답 `200` `PurchaseOrder`
- 에러 `400`(날짜 누락), `404 PO_NOT_FOUND`, `409 PO_CANCELLED`

### 취소 `POST /api/purchase-orders/{id}/cancel` · SHIPPER

본문 없음.

- 응답 `200` `PurchaseOrder` (`status: "CANCELLED"`). 이미 취소된 PO면 그대로 `200`.
- 에러 `404 PO_NOT_FOUND`, `409 PO_HAS_ALLOCATIONS`
  ```json
  { "type": "about:blank", "title": "Conflict", "status": 409,
    "detail": "배정된 품목이 있는 발주는 취소할 수 없습니다. 먼저 부킹에서 배정을 해제하세요.",
    "instance": "/api/purchase-orders/12/cancel", "code": "PO_HAS_ALLOCATIONS" }
  ```

## 6. 부킹 배정

### 조회 `GET /api/bookings/{id}/allocations`

화주는 본인 부킹, 운영자는 전체. 배정이 없으면 `lines: []`.

통합 예시: PO 2건(공급사 2곳)의 라인이 한 부킹에 실렸다.

```json
{
  "bookingId": 7,
  "bookingNo": "BK-000007",
  "bookingStatus": "APPROVED",
  "shipment": { "id": 5, "shipmentNo": "SH-000005", "carrierBookingRef": "PLC0000005", "status": "BOOKED" },
  "editable": true,
  "updatedBy": 3,
  "updatedByRole": "OPERATOR",
  "updatedAt": "2026-11-28T05:10:00Z",
  "lines": [
    {
      "poLineId": 31,
      "poId": 12,
      "poNumber": "PO-2026-0012",
      "supplierName": "Shenzhen Bright Electronics",
      "lineNo": 1,
      "sku": "LED-40W",
      "description": "LED 패널 40W",
      "quantity": 60
    },
    {
      "poLineId": 40,
      "poId": 14,
      "poNumber": "PO-2026-0014",
      "supplierName": "Ningbo Home Goods",
      "lineNo": 1,
      "sku": "MUG-350",
      "description": "머그컵 350ml",
      "quantity": 500
    }
  ]
}
```

| 필드 | 설명 |
|------|------|
| `editable` | 배정을 바꿀 수 있으면 `true`. 부킹 `PENDING`이거나, `APPROVED`이면서 선적 `BOOKED`일 때만 |
| `updatedBy`, `updatedByRole`, `updatedAt` | 이 부킹 배정을 마지막으로 저장한 사용자 id·역할·시각. 배정이 없으면(`lines: []`) 셋 다 `null`. 이력은 제공하지 않는다 |
| `lines[]` | `poId`, `lineNo` 오름차순. `quantity`는 **이 부킹에 배정한** 수량 |

에러 `404 BOOKING_NOT_FOUND`

### 교체 `PUT /api/bookings/{id}/allocations` · SHIPPER, OPERATOR

화주는 본인 부킹, 운영자는 모든 부킹을 바꿀 수 있다. 어느 쪽이든 실을 수 있는 품목은 **부킹 화주의 PO 라인**뿐이다.

이 부킹의 배정 **전체를** 요청 내용으로 바꾼다. 목록에 없는 기존 배정은 해제된다. 빈 배열이면 전부 해제.

```json
{
  "lines": [
    { "poLineId": 31, "quantity": 60 },
    { "poLineId": 40, "quantity": 500 }
  ]
}
```

| 필드 | 규칙 |
|------|------|
| `lines` | 0~200개, 필수(빈 배열 허용) |
| `lines[].poLineId` | 필수. 요청 안에서 중복 불가 |
| `lines[].quantity` | 1 이상 |

검증 순서(먼저 걸린 에러 하나를 돌려준다):
1. 부킹 존재, 화주면 본인 부킹 → `404 BOOKING_NOT_FOUND`
2. 배정 가능 구간(`editable`) → `409 ALLOCATION_LOCKED`
3. `poLineId` 중복 → `400 DUPLICATE_PO_LINE`
4. 라인 존재, 라인의 PO 화주 = 부킹 화주 → `422 PO_LINE_NOT_FOUND`
5. PO 상태 `CARGO_READY` → `409 PO_NOT_CARGO_READY`
6. 라인별 `다른 부킹 배정 합 + 요청 수량 ≤ 발주 수량` → `409 ALLOCATION_EXCEEDS_ORDER`

- 응답 `200` — 조회와 같은 형식(교체 후 결과)
- 같은 요청을 다시 보내도 결과가 같다(멱등)
- 실패하면 기존 배정은 그대로다(전부 반영 또는 전부 미반영)

`ALLOCATION_LOCKED` 예:
```json
{ "type": "about:blank", "title": "Conflict", "status": 409,
  "detail": "출항했거나 취소·거절된 부킹은 배정을 바꿀 수 없습니다: BK-000007 (선적 DEPARTED)",
  "instance": "/api/bookings/7/allocations", "code": "ALLOCATION_LOCKED" }
```

## 7. 공유 타입 (`frontend/src/orders.ts`)

**백엔드만 수정한다.** 프론트는 import만 한다. 백엔드 계획 B0 단계에서 아래 내용 그대로 생성한다.

```ts
import type { BookingStatus, Role, ShipmentRef } from './api'

export type PurchaseOrderStatus = 'OPEN' | 'CARGO_READY' | 'CANCELLED'

/** PO 라인이 실린 부킹 하나 */
export interface PoLineAllocation {
  bookingId: number
  bookingNo: string
  bookingStatus: BookingStatus
  shipment: ShipmentRef | null
  quantity: number
}

export interface PoLine {
  id: number
  lineNo: number
  sku: string
  description: string
  quantity: number
  allocatedQuantity: number
  remainingQuantity: number
  allocations: PoLineAllocation[]
}

export interface PurchaseOrder {
  id: number
  poNumber: string
  shipperId: number
  supplierName: string
  status: PurchaseOrderStatus
  cargoReadyDate: string | null
  createdAt: string
  lines: PoLine[]
}

export interface NewPurchaseOrder {
  poNumber: string
  supplierName: string
  lines: { sku: string; description: string; quantity: number }[]
}

export interface CargoReadyRequest {
  cargoReadyDate: string
}

/** 부킹에 배정된 PO 라인 하나 */
export interface AllocatedLine {
  poLineId: number
  poId: number
  poNumber: string
  supplierName: string
  lineNo: number
  sku: string
  description: string
  quantity: number
}

export interface BookingAllocations {
  bookingId: number
  bookingNo: string
  bookingStatus: BookingStatus
  shipment: ShipmentRef | null
  editable: boolean
  /** 마지막 저장자. 배정이 없으면 null */
  updatedBy: number | null
  updatedByRole: Role | null
  updatedAt: string | null
  lines: AllocatedLine[]
}

export interface AllocationRequest {
  lines: { poLineId: number; quantity: number }[]
}

export type OrderErrorCode =
  | 'DUPLICATE_PO_LINE'
  | 'PO_NOT_FOUND'
  | 'BOOKING_NOT_FOUND'
  | 'PO_NUMBER_DUPLICATE'
  | 'PO_CANCELLED'
  | 'PO_HAS_ALLOCATIONS'
  | 'PO_NOT_CARGO_READY'
  | 'ALLOCATION_EXCEEDS_ORDER'
  | 'ALLOCATION_LOCKED'
  | 'PO_LINE_NOT_FOUND'
```

백엔드 쪽 대응 DTO는 기존 관례대로 `PurchaseOrderService`/`AllocationService` 안의 record(`PurchaseOrderResponse`, `BookingAllocationsResponse` 등)로 둔다. 필드 이름·타입은 위와 1:1로 맞추고, 바꿀 때는 이 문서와 `orders.ts`를 같은 커밋에서 고친다.

## 8. mock 시나리오 (프론트용)

같은 화주 `shipper1`(`shipperId: 1`) 기준.

| 단계 | 호출 | 결과 |
|------|------|------|
| 1 | PO-2026-0012 등록(LED 100, 드라이버 300) | `201`, `OPEN` |
| 2 | 같은 번호로 다시 등록 | `409 PO_NUMBER_DUPLICATE` |
| 3 | 출고 확정 전 부킹 7에 라인 31 배정 | `409 PO_NOT_CARGO_READY` |
| 4 | PO-2026-0012 출고 확정 `2026-12-05` | `200`, `CARGO_READY` |
| 5 | 부킹 7에 라인 31 × 60, PO-2026-0014 라인 40 × 500 | `200` (통합) |
| 6 | 부킹 9에 라인 31 × 50 | `409 ALLOCATION_EXCEEDS_ORDER` (잔량 40) |
| 7 | 부킹 9에 라인 31 × 30 | `200` (분할, 잔량 10) |
| 8 | PO-2026-0012 취소 | `409 PO_HAS_ALLOCATIONS` |
| 9 | 운영자가 부킹 9 거절 | 라인 31 배정 90 → 60, 잔량 40 |
| 9-1 | 운영자가 부킹 7의 라인 40을 500 → 400으로 PUT | `200`, `updatedByRole: "OPERATOR"` |
| 9-2 | 운영자가 부킹 7(화주 1)에 화주 2의 라인을 넣음 | `422 PO_LINE_NOT_FOUND` |
| 10 | 부킹 7의 선적 출항 후 배정 변경 | `409 ALLOCATION_LOCKED`, 조회 시 `editable: false` |
