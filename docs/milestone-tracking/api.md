# 화물 마일스톤 추적·지연 감지: API 명세

- 계획·규칙: [plan.md](plan.md) (단계 규칙 3장, 지연 판정 4장, 권한 5장)
- 공유 타입: [`frontend/src/milestones.ts`](#8-공유-타입) + `frontend/src/api.ts`의 `Shipment` — 백엔드 세션이 브랜치에 **가장 먼저** 커밋하고 프론트 세션이 받아 쓴다. 백엔드 DTO는 이 문서와 1:1로 맞추고, 바꾸면 이 문서와 공유 타입을 같은 커밋에서 바꾸고 커밋 메시지에 `[계약 변경]`을 적는다.

## 1. 공통

| 항목 | 규칙 |
|------|------|
| 인증 | 기존과 같다. `Authorization: Bearer <accessToken>` |
| 형식 | 요청·응답 모두 `application/json` |
| 시각 | UTC ISO-8601 (`2026-12-04T01:12:00Z`). 예정일·실제일·마감 모두 시각(instant)이다. **마이크로초 아래는 버리고 저장·비교·응답한다**(`.123456789Z` → `.123456Z`). 같은 값 재전송 판단도 버린 값으로 한다 |
| 경로의 `{code}` | `MilestoneCode` 대문자 그대로(`DEPARTURE`). 모르는 값은 `400`(code 없음) |
| 소유권 | 화주는 본인 선적만. 다른 화주의 선적은 `404 SHIPMENT_NOT_FOUND`(존재 여부 비노출) |
| 변경 응답 | 모든 변경 API는 **바뀐 선적 전체**(2장 `Shipment`)를 `200`으로 돌려준다. 프론트는 응답으로 화면을 교체한다 |
| 멱등 | 지금 값과 같은 값을 다시 보내면 `200` + 변경 없음, 이력도 늘지 않는다 |

### 엔드포인트 요약

| 메서드 | 경로 | 역할 | 설명 |
|--------|------|------|------|
| GET | `/api/shipments` | 둘 다 | **기존.** 응답에 `milestones`·마감 필드 추가 |
| GET | `/api/shipments/{id}` | 둘 다 | **기존.** 위와 같음 |
| POST | `/api/shipments/{id}/milestones/{code}/plan` | OPERATOR | 예정일 입력·변경 |
| POST | `/api/shipments/{id}/milestones/{code}/actual` | OPERATOR | 실제일 기록·정정 |
| POST | `/api/shipments/{id}/milestones/{code}/undo` | OPERATOR | 실제일 되돌리기(가장 뒤 완료 단계만) |
| PUT | `/api/shipments/{id}/cutoffs` | OPERATOR | 서류·반입 마감 전체 교체 |
| GET | `/api/shipments/{id}/milestone-changes` | 둘 다 | 변경 이력(최신순) |

기존 `POST /api/shipments/{id}/cancel`, `POST /api/bookings/{id}/approve`는 경로·요청이 그대로이고 응답에 2장의 새 필드가 붙는다. 승인 시 선적과 함께 6단계가 생긴다.

### 에러 형식

기존과 같은 RFC 9457 ProblemDetail. 도메인 오류에는 `code`가 있고, 프론트는 `code`로 분기하고 `detail`을 그대로 보여준다(`toApiError`가 이미 이렇게 처리).

```json
{
  "type": "about:blank",
  "title": "Unprocessable Entity",
  "status": 422,
  "detail": "도착 예정일을 늦추려면 지연 사유가 필요합니다: SH-000005 (2026-12-24 → 2026-12-27)",
  "instance": "/api/shipments/5/milestones/ARRIVAL/plan",
  "code": "DELAY_REASON_REQUIRED"
}
```

### 에러 코드

| HTTP | code | 언제 |
|------|------|------|
| 400 | (없음) | 입력 형식 오류: 필수값 누락, 모르는 `code`·`reasonCode`, `note` 500자 초과, 되돌리기 `note` 비어 있음 |
| 401 | (없음) | 토큰 없음·만료 |
| 403 | (없음) | 화주가 변경 API 호출 |
| 404 | `SHIPMENT_NOT_FOUND` | 선적 없음 또는 다른 화주의 선적 |
| 409 | `SHIPMENT_CANCELLED` | 취소된 선적을 변경 |
| 409 | `MILESTONE_NOT_EDITABLE` | `BOOKING_CONFIRMED`(시스템 기록)를 변경 |
| 409 | `MILESTONE_ALREADY_DONE` | 실제일이 있는 단계의 예정일을 변경 |
| 409 | `MILESTONE_UNDO_NOT_ALLOWED` | 가장 뒤 완료 단계가 아니거나, 마지막 기록이 `MANUAL`이 아니거나, 실제일이 없는 단계를 되돌림 |
| 422 | `ACTUAL_IN_FUTURE` | `actualAt > now` |
| 422 | `DELAY_REASON_REQUIRED` | 예정일을 늦추는데 사유 없음 / 실제일이 기준선 + 24h를 넘는데 사유 없음 / 사유 `OTHER`인데 `note` 없음 |

## 2. 선적 응답 형식 (변경)

`GET /api/shipments`, `GET /api/shipments/{id}`, 그리고 이 문서의 모든 변경 API가 같은 형식을 돌려준다. **굵은** 필드가 추가분이다. 기존 필드는 그대로이고, `latestEta`는 항상 `ARRIVAL.plannedAt`과 같다.

```json
{
  "id": 5,
  "shipmentNo": "SH-000005",
  "bookingId": 7,
  "carrierBookingRef": "PLC0000005",
  "pol": "CNSZX",
  "pod": "USLAX",
  "plannedEtd": "2026-12-10",
  "originalEta": "2026-12-24T00:00:00Z",
  "latestEta": "2026-12-27T00:00:00Z",
  "status": "BOOKED",
  "delayed": true,
  "createdAt": "2026-12-02T00:05:00Z",
  "docCutoffAt": "2026-12-08T08:00:00Z",
  "cargoCutoffAt": "2026-12-09T03:00:00Z",
  "milestones": [
    {
      "code": "BOOKING_CONFIRMED",
      "state": "DONE",
      "late": false,
      "originalPlannedAt": "2026-12-02T00:05:00Z",
      "plannedAt": "2026-12-02T00:05:00Z",
      "actualAt": "2026-12-02T00:05:00Z",
      "editable": false,
      "undoable": false,
      "updatedSource": "SYSTEM",
      "updatedBy": null,
      "updatedByRole": null,
      "updatedAt": "2026-12-02T00:05:00Z",
      "reasonCode": null,
      "note": null
    },
    {
      "code": "CARGO_READY",
      "state": "OVERDUE",
      "late": false,
      "originalPlannedAt": "2026-12-01T00:00:00Z",
      "plannedAt": "2026-12-02T00:00:00Z",
      "actualAt": null,
      "editable": true,
      "undoable": false,
      "updatedSource": "MANUAL",
      "updatedBy": 3,
      "updatedByRole": "OPERATOR",
      "updatedAt": "2026-12-02T02:00:00Z",
      "reasonCode": "SUPPLIER_DELAY",
      "note": "원자재 입고 지연, 공급사 회신 대기"
    },
    { "code": "GATE_IN", "state": "UPCOMING", "late": false, "originalPlannedAt": null, "plannedAt": null, "actualAt": null, "editable": true, "undoable": false, "updatedSource": null, "updatedBy": null, "updatedByRole": null, "updatedAt": null, "reasonCode": null, "note": null },
    { "code": "DEPARTURE", "state": "UPCOMING", "late": false, "originalPlannedAt": "2026-12-10T00:00:00Z", "plannedAt": "2026-12-10T00:00:00Z", "actualAt": null, "editable": true, "undoable": false, "updatedSource": "SYSTEM", "updatedBy": null, "updatedByRole": null, "updatedAt": "2026-12-02T00:05:00Z", "reasonCode": null, "note": null },
    { "code": "ARRIVAL", "state": "UPCOMING", "late": false, "originalPlannedAt": "2026-12-24T00:00:00Z", "plannedAt": "2026-12-27T00:00:00Z", "actualAt": null, "editable": true, "undoable": false, "updatedSource": "MANUAL", "updatedBy": 3, "updatedByRole": "OPERATOR", "updatedAt": "2026-12-04T01:12:00Z", "reasonCode": "PORT_CONGESTION", "note": null },
    { "code": "DELIVERY", "state": "UPCOMING", "late": false, "originalPlannedAt": null, "plannedAt": null, "actualAt": null, "editable": true, "undoable": false, "updatedSource": null, "updatedBy": null, "updatedByRole": null, "updatedAt": null, "reasonCode": null, "note": null }
  ]
}
```

(위 예시의 조회 시각은 `2026-12-04T02:00:00Z`. 공급사 출고는 현재 예정일 12-02 + 24h가 지나 `OVERDUE`, 도착 예정이 최초보다 72h 늦어 `delayed=true`.)

### 마일스톤 필드

| 필드 | 타입 | 설명 |
|------|------|------|
| `code` | `MilestoneCode` | 배열은 항상 6개, 단계 순서(plan.md 2장) |
| `state` | `DONE` \| `SKIPPED` \| `OVERDUE` \| `UPCOMING` | 백엔드가 조회 시각 기준으로 계산(plan.md 4장). 프론트는 다시 계산하지 않는다. **취소된 선적은 `OVERDUE`가 되지 않는다**(`UPCOMING`) |
| `late` | boolean | `DONE`이고 `actualAt > originalPlannedAt + 24h`일 때만 `true` |
| `originalPlannedAt` | instant \| null | 기준선. 처음 예정일이 들어갈 때 정해지고 바뀌지 않는다 |
| `plannedAt` | instant \| null | 현재 예정일 |
| `actualAt` | instant \| null | 실제 시각 |
| `editable` | boolean | 예정·실제를 바꿀 수 있는가 = 선적이 취소되지 않음 && `code ≠ BOOKING_CONFIRMED`. **역할은 따지지 않는다**(화주 화면은 역할로 폼을 숨긴다). 완료 단계도 `true`(실제일 정정 가능, 예정일 변경만 409) |
| `undoable` | boolean | 되돌리기 가능 = 취소 안 됨 && 실제일이 있는 가장 뒤 단계 && `updatedSource = MANUAL` |
| `updatedSource` … `note` | | **마지막 변경** 요약. 전체 기록은 7장. 변경이 한 번도 없으면 모두 `null` |

`updatedBy`는 사용자 id다. 화면에는 01번 기능의 배정처럼 역할(`updatedByRole`)로 "운영자"라고 표시한다.

## 3. 예정일 변경

`POST /api/shipments/{id}/milestones/{code}/plan` · OPERATOR

### 요청
```json
{
  "plannedAt": "2026-12-27T00:00:00Z",
  "reasonCode": "PORT_CONGESTION",
  "note": null
}
```

| 필드 | 필수 | 검증 |
|------|------|------|
| `plannedAt` | 예 | instant. 과거도 허용(바로 `OVERDUE`가 될 수 있음) |
| `reasonCode` | 조건부 | `DelayReason`. **현재 `plannedAt`이 있고 새 값이 더 늦을 때 필수** |
| `note` | 조건부 | 500자 이하. `reasonCode = OTHER`면 필수 |

### 처리
1. 선적 행 잠금(`findForUpdate`), 소유권 확인.
2. 취소 → `409 SHIPMENT_CANCELLED`, `BOOKING_CONFIRMED` → `409 MILESTONE_NOT_EDITABLE`, 실제일 있음 → `409 MILESTONE_ALREADY_DONE`.
3. 같은 값이면 변경 없이 `200`.
4. 사유 검증 → `422 DELAY_REASON_REQUIRED`.
5. `plannedAt` 갱신. `originalPlannedAt`이 비어 있으면 같은 값으로 채운다.
6. `code = ARRIVAL`이면 `shipment.latestEta = plannedAt`, `latestEtaAsOf = now`, `delayed` 재계산.
7. 이력 `PLAN` 1행.

### 응답 `200 OK` — 2장 `Shipment`

## 4. 실제일 기록·정정

`POST /api/shipments/{id}/milestones/{code}/actual` · OPERATOR

### 요청
```json
{
  "actualAt": "2026-12-11T06:30:00Z",
  "reasonCode": "VESSEL_SCHEDULE",
  "note": "모선 입항 지연으로 하루 늦게 출항"
}
```

| 필드 | 필수 | 검증 |
|------|------|------|
| `actualAt` | 예 | instant, `≤ now`. 아니면 `422 ACTUAL_IN_FUTURE` |
| `reasonCode` | 조건부 | **`originalPlannedAt`이 있고 `actualAt > originalPlannedAt + 24h`일 때 필수** |
| `note` | 조건부 | 500자 이하. `OTHER`면 필수 |

### 처리
1. 잠금·소유권·취소·`BOOKING_CONFIRMED` 검사(3장과 같음).
2. 같은 값이면 변경 없이 `200`.
3. 미래 시각·사유 검증.
4. `actualAt` 갱신(이미 있으면 정정). 순서 검사는 하지 않는다(앞 단계가 비어 있어도 된다).
5. 상태 재계산: `ARRIVAL` 실제일 있음 → `ARRIVED`(+ `delayed=false`), 아니면 `DEPARTURE` 실제일 있음 → `DEPARTED`, 아니면 `BOOKED`.
6. 이력 `ACTUAL` 1행(정정이면 `beforeAt`에 이전 값).

### 응답 `200 OK` — 2장 `Shipment`

출항 기록 후 `status`가 `DEPARTED`가 되므로, 그 부킹의 `GET /api/bookings/{id}/allocations`는 `editable: false`, `PUT`은 `409 ALLOCATION_LOCKED`가 된다(01번 기능 규칙, 코드 변경 없음).

## 5. 되돌리기

`POST /api/shipments/{id}/milestones/{code}/undo` · OPERATOR

### 요청
```json
{ "note": "다른 선적(SH-000006)에 넣을 출항 기록을 잘못 입력" }
```

| 필드 | 필수 | 검증 |
|------|------|------|
| `note` | 예 | 1~500자. 비어 있으면 `400` |

### 처리
1. 잠금·소유권·취소 검사.
2. 그 단계가 `undoable`이 아니면 `409 MILESTONE_UNDO_NOT_ALLOWED`(실제일 없음·가장 뒤 완료 단계 아님·마지막 기록이 `MANUAL` 아님 모두 같은 코드, `detail`에 이유).
3. `actualAt = null`, 상태 재계산(예: 출항 되돌리기 → `BOOKED`), `delayed` 재계산.
4. 이력 `UNDO` 1행(`beforeAt` = 지운 값, `afterAt` = null).

### 응답 `200 OK` — 2장 `Shipment`

## 6. 마감 변경

`PUT /api/shipments/{id}/cutoffs` · OPERATOR

두 값을 **함께 교체**한다. `null`이면 지운다.

### 요청
```json
{
  "docCutoffAt": "2026-12-08T08:00:00Z",
  "cargoCutoffAt": "2026-12-09T03:00:00Z"
}
```

| 필드 | 필수 | 검증 |
|------|------|------|
| `docCutoffAt` | 아니오 | instant. 생략하거나 null이면 지운다 |
| `cargoCutoffAt` | 아니오 | instant. 생략하거나 null이면 지운다 |

- 사유는 받지 않는다(마감은 선사가 정해 통보하는 값이라 "지연"이 아니다).
- 취소된 선적 → `409 SHIPMENT_CANCELLED`. 출항 후에도 바꿀 수 있다(기록 정정용).
- 바뀐 값마다 이력 `PLAN` 1행(`subject` = `DOC_CUTOFF` / `CARGO_CUTOFF`). 둘 다 같으면 이력 없음.

### 응답 `200 OK` — 2장 `Shipment`

## 7. 변경 이력

`GET /api/shipments/{id}/milestone-changes` · SHIPPER(본인), OPERATOR

최신순(`id` 내림차순). 페이지 없음(선적 하나의 이력은 수십 건 수준).

### 응답 `200 OK`
```json
[
  {
    "id": 41,
    "subject": "ARRIVAL",
    "changeType": "PLAN",
    "beforeAt": "2026-12-24T00:00:00Z",
    "afterAt": "2026-12-27T00:00:00Z",
    "reasonCode": "PORT_CONGESTION",
    "note": null,
    "source": "MANUAL",
    "changedBy": 3,
    "changedByRole": "OPERATOR",
    "changedAt": "2026-12-04T01:12:00Z"
  },
  {
    "id": 38,
    "subject": "DOC_CUTOFF",
    "changeType": "PLAN",
    "beforeAt": null,
    "afterAt": "2026-12-08T08:00:00Z",
    "reasonCode": null,
    "note": null,
    "source": "MANUAL",
    "changedBy": 3,
    "changedByRole": "OPERATOR",
    "changedAt": "2026-12-02T02:05:00Z"
  },
  {
    "id": 30,
    "subject": "BOOKING_CONFIRMED",
    "changeType": "ACTUAL",
    "beforeAt": null,
    "afterAt": "2026-12-02T00:05:00Z",
    "reasonCode": null,
    "note": null,
    "source": "SYSTEM",
    "changedBy": null,
    "changedByRole": null,
    "changedAt": "2026-12-02T00:05:00Z"
  }
]
```

| 필드 | 설명 |
|------|------|
| `subject` | `MilestoneCode` 6개 또는 `DOC_CUTOFF`, `CARGO_CUTOFF` |
| `changeType` | `PLAN`(예정·마감 변경), `ACTUAL`(실제 기록·정정), `UNDO`(되돌리기) |
| `beforeAt` / `afterAt` | 바뀌기 전·후 값. 처음 입력이면 `beforeAt = null`, 되돌리기면 `afterAt = null` |
| `source` | `SYSTEM`(승인 시 자동), `MANUAL`(운영자), `CARRIER`(M3 선사 이벤트) |
| `changedBy` / `changedByRole` | `MANUAL`일 때만 값이 있다 |

선적 생성 시 3행이 자동으로 생긴다: `BOOKING_CONFIRMED` `ACTUAL`, `DEPARTURE` `PLAN`, `ARRIVAL` `PLAN`(모두 SYSTEM, plan.md 7장).

## 8. 공유 타입

### `frontend/src/api.ts` — `Shipment`에 필드 추가
```ts
import type { Milestone } from './milestones'

export interface Shipment {
  // …기존 필드 그대로
  docCutoffAt: string | null
  cargoCutoffAt: string | null
  milestones: Milestone[]
}
```

### `frontend/src/milestones.ts` (신규)
```ts
import type { Role } from './api'

/** 단계 순서 = 배열 순서 */
export const MILESTONE_CODES = ['BOOKING_CONFIRMED', 'CARGO_READY', 'GATE_IN', 'DEPARTURE', 'ARRIVAL', 'DELIVERY'] as const
export type MilestoneCode = (typeof MILESTONE_CODES)[number]

export type MilestoneState = 'DONE' | 'SKIPPED' | 'OVERDUE' | 'UPCOMING'
export type ChangeSource = 'SYSTEM' | 'MANUAL' | 'CARRIER'
export type DelayReason =
  | 'SUPPLIER_DELAY'
  | 'DOCUMENTATION'
  | 'CUSTOMS'
  | 'PORT_CONGESTION'
  | 'VESSEL_SCHEDULE'
  | 'WEATHER'
  | 'OTHER'

export interface Milestone {
  code: MilestoneCode
  state: MilestoneState
  late: boolean
  originalPlannedAt: string | null
  plannedAt: string | null
  actualAt: string | null
  editable: boolean
  undoable: boolean
  /** 마지막 변경 요약. 변경이 없으면 모두 null */
  updatedSource: ChangeSource | null
  updatedBy: number | null
  updatedByRole: Role | null
  updatedAt: string | null
  reasonCode: DelayReason | null
  note: string | null
}

export type ChangeSubject = MilestoneCode | 'DOC_CUTOFF' | 'CARGO_CUTOFF'
export type ChangeType = 'PLAN' | 'ACTUAL' | 'UNDO'

export interface MilestoneChange {
  id: number
  subject: ChangeSubject
  changeType: ChangeType
  beforeAt: string | null
  afterAt: string | null
  reasonCode: DelayReason | null
  note: string | null
  source: ChangeSource
  changedBy: number | null
  changedByRole: Role | null
  changedAt: string
}

export interface PlanRequest { plannedAt: string; reasonCode: DelayReason | null; note: string | null }
export interface ActualRequest { actualAt: string; reasonCode: DelayReason | null; note: string | null }
export interface UndoRequest { note: string }
export interface CutoffsRequest { docCutoffAt: string | null; cargoCutoffAt: string | null }

export type MilestoneErrorCode =
  | 'SHIPMENT_NOT_FOUND'
  | 'SHIPMENT_CANCELLED'
  | 'MILESTONE_NOT_EDITABLE'
  | 'MILESTONE_ALREADY_DONE'
  | 'MILESTONE_UNDO_NOT_ALLOWED'
  | 'ACTUAL_IN_FUTURE'
  | 'DELAY_REASON_REQUIRED'

export const MILESTONE_LABELS: Record<MilestoneCode, string> = {
  BOOKING_CONFIRMED: '부킹 승인',
  CARGO_READY: '공급사 출고',
  GATE_IN: '선적항 반입',
  DEPARTURE: '출항',
  ARRIVAL: '도착',
  DELIVERY: '인도',
}

export const DELAY_REASON_LABELS: Record<DelayReason, string> = {
  SUPPLIER_DELAY: '공급사 출고 지연',
  DOCUMENTATION: '서류 미비',
  CUSTOMS: '통관 지연',
  PORT_CONGESTION: '항만 혼잡',
  VESSEL_SCHEDULE: '선사 스케줄 변경',
  WEATHER: '기상 악화',
  OTHER: '기타',
}
```

### 백엔드 대응
- 기존 관례대로 서비스 안의 record로 둔다: `ShipmentService.ShipmentResponse`에 필드 추가, `MilestoneService.MilestoneResponse`, `MilestoneService.MilestoneChangeResponse`.
- 요청 record는 `MilestoneController` 안에: `PlanRequest(@NotNull Instant plannedAt, DelayReason reasonCode, @Size(max = 500) String note)`, `ActualRequest(@NotNull Instant actualAt, …)`, `UndoRequest(@NotBlank @Size(max = 500) String note)`, `CutoffsRequest(Instant docCutoffAt, Instant cargoCutoffAt)`.
- enum은 이름 그대로 직렬화(`MilestoneCode`, `DelayReason`, `ChangeSource`). 필드 이름·타입·null 여부는 위 TS와 1:1.

## 9. mock 시나리오 (프론트용)

운영자 `operator`(id 3), 화주 `shipper1`(id 1)의 선적 `SH-000005`(id 5). 조회 시각 `2026-12-04T02:00:00Z`.

| 단계 | 호출 | 결과 |
|------|------|------|
| 1 | 부킹 7 승인 직후 `GET /api/shipments/5` | 부킹 승인 `DONE`, 출항 12-10·도착 12-24 `UPCOMING`, 나머지 예정 없음 |
| 2 | 공급사 출고 예정 `2026-12-01T00:00:00Z` | `200`, 바로 `OVERDUE`(12-02 00:00 지남) |
| 3 | 공급사 출고 예정 12-01 → 12-02, 사유 없음 | `422 DELAY_REASON_REQUIRED` |
| 4 | 같은 변경 + `SUPPLIER_DELAY` | `200`, `originalPlannedAt`은 12-01 그대로 |
| 5 | 마감: 서류 12-08 08:00, 반입 12-09 03:00 | `200`, 이력 2행 |
| 6 | 도착 예정 12-24 → 12-27 + `PORT_CONGESTION` | `200`, `latestEta` 12-27, `delayed: true` |
| 7 | 화주가 같은 변경 시도 | `403` |
| 8 | 출항 실제 `2026-12-05T00:00:00Z` | `422 ACTUAL_IN_FUTURE` |
| 9 | (12-11로 시각 이동) 출항 실제 12-11 06:30, 사유 없음 | `422 DELAY_REASON_REQUIRED`(기준선 12-10 + 24h 초과) |
| 10 | 같은 요청 + `VESSEL_SCHEDULE` | `200`, `status: DEPARTED`, 출항 `DONE` `late: true`, 공급사 출고·반입 `SKIPPED`, 배정 `editable: false` |
| 11 | 공급사 출고 되돌리기 | `409 MILESTONE_UNDO_NOT_ALLOWED`(실제일 없음) |
| 12 | 부킹 승인 되돌리기 | `409 MILESTONE_UNDO_NOT_ALLOWED`(SYSTEM) |
| 13 | 출항 되돌리기 + 메모 | `200`, `status: BOOKED`, 배정 다시 `editable: true` |
| 14 | 운영자가 선적 6 취소 후 출항 기록 | `409 SHIPMENT_CANCELLED` |
| 15 | 화주 2로 `GET /api/shipments/5/milestone-changes` | `404 SHIPMENT_NOT_FOUND` |
