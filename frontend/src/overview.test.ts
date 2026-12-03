import { describe, expect, it } from 'vitest'
import type { Booking, Quote, Shipment } from './api'
import { summarize, timeLeft } from './overview'

const NOW = new Date('2026-12-01T00:00:00Z')

const quote = (id: number, status: Quote['status'], validUntil: string) => ({ id, status, validUntil }) as Quote
const booking = (id: number, status: Booking['status'], decidedAt: string | null = null) => ({ id, status, decidedAt }) as Booking
const shipment = (id: number, status: Shipment['status'], delayed = false) => ({ id, status, delayed, milestones: [] }) as unknown as Shipment

describe('summarize', () => {
  it('수락 가능한 견적 중 48시간 안에 만료되는 것만 기한 순으로 고른다', () => {
    const result = summarize(
      [
        quote(1, 'ISSUED', '2026-12-05T00:00:00Z'),
        quote(2, 'ISSUED', '2026-12-02T12:00:00Z'),
        quote(3, 'ISSUED', '2026-12-01T06:00:00Z'),
        quote(4, 'ACCEPTED', '2026-12-01T06:00:00Z'),
        quote(5, 'EXPIRED', '2026-11-30T00:00:00Z'),
      ],
      [],
      [],
      NOW,
    )
    expect(result.openQuotes.map((q) => q.id)).toEqual([1, 2, 3])
    expect(result.expiringQuotes.map((q) => q.id)).toEqual([3, 2])
  })

  it('부킹은 승인 대기와 최근 24시간 처리 건을 나눈다', () => {
    const result = summarize(
      [],
      [booking(1, 'PENDING'), booking(2, 'APPROVED', '2026-11-30T01:00:00Z'), booking(3, 'REJECTED', '2026-11-29T23:00:00Z')],
      [],
      NOW,
    )
    expect(result.pendingBookings.map((b) => b.id)).toEqual([1])
    expect(result.decidedLastDay.map((b) => b.id)).toEqual([2])
  })

  it('예약·운송 중 선적만 진행 중으로 세고 지연은 그 안에서 센다', () => {
    const result = summarize([], [], [shipment(1, 'BOOKED', true), shipment(2, 'DEPARTED'), shipment(3, 'ARRIVED'), shipment(4, 'CANCELLED', true)], NOW)
    expect(result.activeShipments.map((s) => s.id)).toEqual([1, 2])
    expect(result.delayedShipments.map((s) => s.id)).toEqual([1])
    expect(result.arrivedShipments.map((s) => s.id)).toEqual([3])
  })
})

describe('timeLeft', () => {
  it('48시간 미만은 시간, 그 이상은 일로 보여준다', () => {
    expect(timeLeft('2026-12-02T07:30:00Z', NOW)).toBe('31시간 남음')
    expect(timeLeft('2026-12-04T00:00:00Z', NOW)).toBe('3일 남음')
    expect(timeLeft('2026-11-30T00:00:00Z', NOW)).toBe('0시간 남음')
  })
})
