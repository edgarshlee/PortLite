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
