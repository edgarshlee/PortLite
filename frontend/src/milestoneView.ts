import type { Shipment } from './api'
import { MILESTONE_LABELS, type Milestone, type MilestoneCode } from './milestones'

const HOUR = 60 * 60 * 1000

/** 마감이 이 시간 안에 오면 "임박"으로 강조한다. */
export const CUTOFF_WARNING_HOURS = 48

/** 화면의 data-state. done = 채운 원, next = 빈 원 + 강조, todo = 회색 빈 원, late = 빨간 원 */
export type StepState = 'done' | 'next' | 'todo' | 'late'

export interface StepView {
  milestone: Milestone
  label: string
  state: StepState
  /** 뒤 단계가 끝났는데 기록이 없는 단계 */
  skipped: boolean
}

/**
 * 백엔드가 계산한 state를 화면 상태로 바꾼다(plan.md 4장). 지연 판정은 다시 하지 않는다.
 * 첫 미완료 단계가 다음 단계(next)이고, 지연(OVERDUE)이면 late가 이긴다.
 */
export function milestoneSteps(milestones: Milestone[]): StepView[] {
  const next = milestones.findIndex((m) => m.state === 'UPCOMING' || m.state === 'OVERDUE')
  return milestones.map((milestone, index) => ({
    milestone,
    label: MILESTONE_LABELS[milestone.code],
    skipped: milestone.state === 'SKIPPED',
    state: milestone.state === 'DONE' ? 'done' : milestone.state === 'OVERDUE' ? 'late' : index === next ? 'next' : 'todo',
  }))
}

/** 지연 배지: 도착이 처음 약속보다 밀렸거나(delayed) 예정일이 지난 미완료 단계가 있다. */
export const isDelayed = (shipment: Shipment) => shipment.delayed || shipment.milestones.some((m) => m.state === 'OVERDUE')

export const milestoneOf = (shipment: Shipment, code: MilestoneCode) => shipment.milestones.find((m) => m.code === code)

// 저장은 UTC(오너 결정)라 화면도 UTC로 보여준다. 날짜만 고른 예정일(00:00Z)이 시간대 때문에 하루 밀리지 않게 하려는 것
/** 표에서 쓰는 MM-DD */
export const shortDate = (instant: string) => new Date(instant).toISOString().slice(5, 10)
/** 상세에서 쓰는 YYYY-MM-DD HH:mm */
export const fullDateTime = (instant: string) => new Date(instant).toISOString().slice(0, 16).replace('T', ' ')
/** datetime-local 입력값(UTC로 해석) ↔ instant */
export const toInputValue = (instant: string | null) => (instant ? new Date(instant).toISOString().slice(0, 16) : '')
export const fromInputValue = (value: string) => new Date(`${value}:00Z`).toISOString()
/** 입력을 instant로. 손대지 않은 칸(분 단위로 잘려 보이는 원래 값)은 원래 instant를 그대로 돌려 초 이하가 잘리지 않게 한다 */
export const inputToInstant = (value: string, original: string | null) =>
  original && value === toInputValue(original) ? original : value ? fromInputValue(value) : null

/** "3일 남음", "5시간 남음", "2일 지남" */
export function relativeTime(instant: string, now = new Date()): string {
  const diff = new Date(instant).getTime() - now.getTime()
  const hours = Math.floor(Math.abs(diff) / HOUR)
  const amount = hours < 24 ? `${hours}시간` : `${Math.floor(hours / 24)}일`
  return diff >= 0 ? `${amount} 남음` : `${amount} 지남`
}

export type CutoffTone = 'passed' | 'soon' | 'later'

export function cutoffTone(instant: string, now = new Date()): CutoffTone {
  const diff = new Date(instant).getTime() - now.getTime()
  return diff < 0 ? 'passed' : diff <= CUTOFF_WARNING_HOURS * HOUR ? 'soon' : 'later'
}

/** 단계 옆에 쓰는 날짜 한 줄: 실제가 있으면 실제, 없으면 예정. */
export function stepDate(m: Milestone): string {
  if (m.actualAt) return `${shortDate(m.actualAt)} 완료`
  if (m.plannedAt) return `${shortDate(m.plannedAt)} 예정`
  return '예정 없음'
}

/** 예정일이 기준선과 다르면 "최초 MM-DD"를 덧붙인다. */
export const rescheduledFrom = (m: Milestone) =>
  m.originalPlannedAt && m.plannedAt && m.originalPlannedAt !== m.plannedAt ? shortDate(m.originalPlannedAt) : null
