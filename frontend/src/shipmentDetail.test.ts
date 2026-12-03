import { describe, expect, it } from 'vitest'
import { ApiError, type Shipment } from './api'
import { MILESTONE_CODES, type Milestone } from './milestones'
import { detailReducer, editAllowed, initialDetail } from './shipmentDetail'

const ms = (over: Partial<Record<string, Partial<Milestone>>> = {}) =>
  MILESTONE_CODES.map((code) => ({ code, editable: code !== 'BOOKING_CONFIRMED', undoable: false, actualAt: null, ...over[code] }) as Milestone)
const shipment = (status: Shipment['status'], over = {}) => ({ id: 1, status, milestones: ms(over) }) as unknown as Shipment

describe('detailReducer', () => {
  it('409로 다시 받아도 실패 사유는 남고, 다음 편집을 시작하면 지운다', () => {
    const error = new ApiError(409, '취소된 선적은 바꿀 수 없습니다: SH-000003', 'SHIPMENT_CANCELLED')
    const opened = detailReducer({ ...initialDetail, saved: shipment('BOOKED') }, { type: 'start', edit: { kind: 'cutoffs' } })
    const stale = detailReducer(opened, { type: 'stale', error })
    expect(stale.saved).toBeNull()
    expect(stale.error?.message).toBe('취소된 선적은 바꿀 수 없습니다: SH-000003')
    // 다시 받은 선적이 취소 상태라 폼은 닫히지만(editAllowed) 오류는 그대로다
    expect(editAllowed(stale.edit!, shipment('CANCELLED'))).toBe(false)
    expect(detailReducer(stale, { type: 'close' }).error).toBe(error)
    expect(detailReducer(stale, { type: 'start', edit: { kind: 'cutoffs' } }).error).toBeNull()
  })

  it('저장 성공은 폼을 닫고 알림을 남긴다', () => {
    const next = detailReducer({ ...initialDetail, edit: { kind: 'cutoffs' } }, { type: 'done', shipment: shipment('BOOKED'), message: '마감을 저장했습니다.' })
    expect(next.edit).toBeNull()
    expect(next.notice).toBe('마감을 저장했습니다.')
  })
})

describe('editAllowed', () => {
  it('다른 운영자가 실제일을 기록하면 예정 변경 폼은 더 이상 불가, 실제 정정은 가능', () => {
    const done = shipment('BOOKED', { GATE_IN: { actualAt: '2026-12-01T00:00:00Z' } })
    expect(editAllowed({ kind: 'plan', code: 'GATE_IN' }, shipment('BOOKED'))).toBe(true)
    expect(editAllowed({ kind: 'plan', code: 'GATE_IN' }, done)).toBe(false)
    expect(editAllowed({ kind: 'actual', code: 'GATE_IN' }, done)).toBe(true)
  })

  it('되돌리기는 undoable일 때만, 취소된 선적은 모두 불가', () => {
    expect(editAllowed({ kind: 'undo', code: 'DEPARTURE' }, shipment('DEPARTED', { DEPARTURE: { undoable: true } }))).toBe(true)
    expect(editAllowed({ kind: 'undo', code: 'DEPARTURE' }, shipment('DEPARTED'))).toBe(false)
    expect(editAllowed({ kind: 'cutoffs' }, shipment('CANCELLED'))).toBe(false)
  })
})
