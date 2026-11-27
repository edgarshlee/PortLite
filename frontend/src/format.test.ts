import { describe, expect, it } from 'vitest'
import { toApiError } from './api'
import { addDays, cargoSummary, formatAmount, tomorrowUtc } from './format'

describe('formatAmount', () => {
  it('천 단위 구분 기호를 넣고 소수 자릿수는 그대로 둔다', () => {
    expect(formatAmount('9210.00')).toBe('9,210.00')
    expect(formatAmount('620000')).toBe('620,000')
    expect(formatAmount('120')).toBe('120')
    expect(formatAmount('-1234567.5')).toBe('-1,234,567.5')
  })
})

describe('날짜', () => {
  it('월말을 넘겨 운송일수를 더한다', () => {
    expect(addDays('2026-12-20', 14)).toBe('2027-01-03')
  })

  it('최소 출항일은 UTC 기준 내일이다', () => {
    // 한국 시간 12월 2일 오전 8시는 UTC로 12월 1일
    expect(tomorrowUtc(new Date('2026-12-01T23:00:00Z'))).toBe('2026-12-02')
  })
})

describe('cargoSummary', () => {
  it('FCL은 타입별 수량, LCL은 부피와 중량을 보여준다', () => {
    expect(cargoSummary({ mode: 'FCL', containers: [{ containerType: '40HC', quantity: 2 }, { containerType: '20GP', quantity: 1 }], cbm: null, weightKg: null }))
      .toBe('40HC×2, 20GP×1')
    expect(cargoSummary({ mode: 'LCL', containers: [], cbm: '2.5', weightKg: '3200' })).toBe('2.5 CBM, 3,200 kg')
  })
})

describe('toApiError', () => {
  it('도메인 오류는 서버 문구와 코드를 쓴다', () => {
    const error = toApiError(422, { code: 'RATE_NOT_FOUND', detail: '해당 항로·출항일에 적용할 운임이 없습니다: 40HC' })
    expect(error.code).toBe('RATE_NOT_FOUND')
    expect(error.message).toContain('40HC')
  })

  it('코드가 없는 검증 오류와 본문 없는 응답은 상태별 안내로 바꾼다', () => {
    expect(toApiError(400, { detail: 'Invalid request content.' }).message).toBe('입력값을 확인하세요.')
    expect(toApiError(403, null).message).toBe('이 작업을 할 권한이 없습니다.')
    expect(toApiError(503, null).message).toContain('503')
  })
})
