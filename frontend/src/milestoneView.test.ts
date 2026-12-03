import { describe, expect, it } from 'vitest'
import type { Shipment } from './api'
import { cutoffTone, inputToInstant, isDelayed, milestoneSteps, relativeTime, rescheduledFrom, shortDate, stepDate } from './milestoneView'
import { MILESTONE_CODES, type Milestone, type MilestoneState } from './milestones'

const milestone = (state: MilestoneState, extra: Partial<Milestone> = {}): Milestone => ({
  code: 'CARGO_READY', state, late: false, originalPlannedAt: null, plannedAt: null, actualAt: null,
  editable: true, undoable: false, updatedSource: null, updatedBy: null, updatedByRole: null, updatedAt: null,
  reasonCode: null, note: null, ...extra,
})
const six = (...states: MilestoneState[]) => states.map((state, i) => milestone(state, { code: MILESTONE_CODES[i] }))

describe('milestoneSteps', () => {
  it('완료는 done, 첫 미완료는 next, 나머지는 todo', () => {
    const steps = milestoneSteps(six('DONE', 'UPCOMING', 'UPCOMING', 'UPCOMING', 'UPCOMING', 'UPCOMING'))
    expect(steps.map((s) => s.state)).toEqual(['done', 'next', 'todo', 'todo', 'todo', 'todo'])
    expect(steps[1].label).toBe('공급사 출고')
  })

  it('지연된 첫 미완료 단계는 next가 아니라 late', () => {
    const steps = milestoneSteps(six('DONE', 'OVERDUE', 'UPCOMING', 'UPCOMING', 'UPCOMING', 'UPCOMING'))
    expect(steps.map((s) => s.state)).toEqual(['done', 'late', 'todo', 'todo', 'todo', 'todo'])
  })

  it('뒤 단계가 끝나 건너뛴 단계는 todo + skipped, 다음 단계는 그 뒤', () => {
    const steps = milestoneSteps(six('DONE', 'SKIPPED', 'SKIPPED', 'DONE', 'UPCOMING', 'UPCOMING'))
    expect(steps.map((s) => s.state)).toEqual(['done', 'todo', 'todo', 'done', 'next', 'todo'])
    expect(steps.filter((s) => s.skipped)).toHaveLength(2)
  })
})

describe('isDelayed', () => {
  const shipment = (delayed: boolean, states: MilestoneState[]) => ({ delayed, milestones: six(...states) }) as Shipment
  it('ETA 지연이나 OVERDUE 단계가 있으면 지연', () => {
    expect(isDelayed(shipment(true, ['DONE', 'UPCOMING']))).toBe(true)
    expect(isDelayed(shipment(false, ['DONE', 'OVERDUE']))).toBe(true)
    expect(isDelayed(shipment(false, ['DONE', 'UPCOMING']))).toBe(false)
  })
})

describe('날짜 표시', () => {
  const now = new Date('2026-12-04T02:00:00Z')

  it('UTC 날짜로 보여준다', () => {
    expect(shortDate('2026-12-10T00:00:00Z')).toBe('12-10')
    expect(stepDate(milestone('DONE', { plannedAt: '2026-12-10T00:00:00Z', actualAt: '2026-12-11T06:30:00Z' }))).toBe('12-11 완료')
    expect(stepDate(milestone('UPCOMING', { plannedAt: '2026-12-10T00:00:00Z' }))).toBe('12-10 예정')
    expect(stepDate(milestone('UPCOMING'))).toBe('예정 없음')
  })

  it('예정이 기준선과 다를 때만 최초 날짜', () => {
    expect(rescheduledFrom(milestone('UPCOMING', { originalPlannedAt: '2026-12-24T00:00:00Z', plannedAt: '2026-12-27T00:00:00Z' }))).toBe('12-24')
    expect(rescheduledFrom(milestone('UPCOMING', { originalPlannedAt: '2026-12-24T00:00:00Z', plannedAt: '2026-12-24T00:00:00Z' }))).toBeNull()
  })

  it('남은/지난 시간', () => {
    expect(relativeTime('2026-12-08T08:00:00Z', now)).toBe('4일 남음')
    expect(relativeTime('2026-12-04T07:00:00Z', now)).toBe('5시간 남음')
    expect(relativeTime('2026-12-02T00:00:00Z', now)).toBe('2일 지남')
  })

  it('손대지 않은 입력은 원래 instant(초·밀리초 포함)를 유지한다', () => {
    expect(inputToInstant('2026-12-08T09:10', '2026-12-08T09:10:37.123Z')).toBe('2026-12-08T09:10:37.123Z')
    expect(inputToInstant('2026-12-08T09:11', '2026-12-08T09:10:37.123Z')).toBe('2026-12-08T09:11:00.000Z')
    expect(inputToInstant('', '2026-12-08T09:10:37.123Z')).toBeNull()
    expect(inputToInstant('2026-12-08T09:10', null)).toBe('2026-12-08T09:10:00.000Z')
  })

  it('마감 48시간 안은 임박, 지났으면 지남', () => {
    expect(cutoffTone('2026-12-06T02:00:00Z', now)).toBe('soon')
    expect(cutoffTone('2026-12-06T02:00:01Z', now)).toBe('later')
    expect(cutoffTone('2026-12-04T01:59:59Z', now)).toBe('passed')
  })
})
