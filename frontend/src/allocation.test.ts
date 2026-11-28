import { describe, expect, it } from 'vitest'
import { activeNavPath, allocationRows, currentAllocation, withLatestStatus } from './allocation'
import type { Booking } from './api'
import type { BookingAllocations, PurchaseOrder } from './orders'

// 발주 100개 중 이 부킹(7)이 85, 다른 부킹(9)이 10을 가진 시점의 발주 조회
const order: PurchaseOrder = {
  id: 1, poNumber: 'PO-1', shipperId: 1, supplierName: 'S', status: 'CARGO_READY', cargoReadyDate: '2026-12-05', createdAt: '',
  lines: [{
    id: 11, lineNo: 1, sku: 'A', description: '품목 A', quantity: 100, allocatedQuantity: 95, remainingQuantity: 5,
    allocations: [
      { bookingId: 7, bookingNo: 'BK-7', bookingStatus: 'APPROVED', shipment: null, quantity: 85 },
      { bookingId: 9, bookingNo: 'BK-9', bookingStatus: 'APPROVED', shipment: null, quantity: 10 },
    ],
  }],
}

const allocation = (quantity: number, overrides: Partial<BookingAllocations> = {}): BookingAllocations => ({
  bookingId: 7, bookingNo: 'BK-7', bookingStatus: 'APPROVED', shipment: null, editable: true,
  updatedBy: 3, updatedByRole: 'OPERATOR', updatedAt: '2026-11-28T00:00:00Z',
  lines: [{ poLineId: 11, poId: 1, poNumber: 'PO-1', supplierName: 'S', lineNo: 1, sku: 'A', description: '품목 A', quantity }],
  ...overrides,
})

describe('allocationRows', () => {
  it('저장 직후 원래 수량을 다시 넣으면 변경으로 본다 (85 → 80 저장 후 85 재입력)', () => {
    // 발주 목록은 다시 부르지 않았으므로 여전히 85 시점이고, 배정 응답만 80으로 바뀌었다
    const [row] = allocationRows([order], allocation(80), { 11: '85' })
    expect(row.saved).toBe(80)
    expect(row.changed).toBe(true)
    expect(row.invalid).toBe(false)
  })

  it('저장한 값과 같으면 변경 없음', () => {
    const [row] = allocationRows([order], allocation(80), { 11: '80' })
    expect(row.changed).toBe(false)
  })

  it('가능 수량은 다른 부킹 배정분만 빼고 계산한다', () => {
    const [row] = allocationRows([order], allocation(80), { 11: '91' })
    expect(row.others).toBe(10)
    expect(row.limit).toBe(90)
    expect(row.invalid).toBe(true)
    expect(row.message).toBe('90 이하로 줄이세요.')
  })

  it('수량 충돌 후 다시 조회한 발주로 상한이 줄어도 입력값은 그대로 두고 오류로 표시한다', () => {
    const conflicted: PurchaseOrder = {
      ...order,
      lines: [{ ...order.lines[0], allocatedQuantity: 100, remainingQuantity: 0, allocations: [
        { bookingId: 7, bookingNo: 'BK-7', bookingStatus: 'APPROVED', shipment: null, quantity: 15 },
        { bookingId: 9, bookingNo: 'BK-9', bookingStatus: 'APPROVED', shipment: null, quantity: 85 },
      ] }],
    }
    const [row] = allocationRows([conflicted], allocation(15), { 11: '40' })
    expect(row.value).toBe('40')
    expect(row.limit).toBe(15)
    expect(row.message).toBe('15 이하로 줄이세요.')
  })

  it('숫자가 아니면 오류 문구가 다르다', () => {
    const [row] = allocationRows([order], allocation(80), { 11: '8a' })
    expect(row.invalid).toBe(true)
    expect(row.message).toBe('숫자만 넣을 수 있습니다.')
  })
})

describe('withLatestStatus', () => {
  const booking = (id: number, status: Booking['status']): Booking => ({
    id, bookingNo: `BK-${id}`, status, quoteId: id, shipperId: 1, pol: 'KRPUS', pod: 'USLAX', mode: 'FCL',
    etd: '2026-12-10', createdAt: '', decidedAt: null, rejectReason: null, shipment: null,
  })

  it('다른 세션에서 거절된 뒤 잠금 재조회 결과가 오래된 목록의 승인 대기를 덮는다', () => {
    const stale = [booking(7, 'PENDING'), booking(9, 'PENDING')]
    const latest = withLatestStatus(stale, allocation(80, { bookingStatus: 'REJECTED', editable: false }))
    expect(latest.find((b) => b.id === 7)?.status).toBe('REJECTED')
    expect(latest.find((b) => b.id === 9)?.status).toBe('PENDING')
  })
})

describe('currentAllocation', () => {
  it('같은 응답에서 저장한 값이면 저장 결과를 쓴다', () => {
    const data = allocation(85)
    const saved = allocation(80)
    expect(currentAllocation(data, { base: data, value: saved })).toBe(saved)
  })

  it('다른 부킹에 갔다가 돌아와 새로 받은 응답이 오면 예전 저장 결과(승인 대기)를 버린다', () => {
    const before = allocation(85, { bookingStatus: 'PENDING' })
    const stale = { base: before, value: allocation(80, { bookingStatus: 'PENDING' }) }
    // 다른 세션에서 승인된 뒤 같은 부킹으로 돌아와 다시 받은 응답
    const refetched = allocation(80, { bookingStatus: 'APPROVED', shipment: { id: 5, shipmentNo: 'SH-5', carrierBookingRef: 'R', status: 'BOOKED' } })
    expect(currentAllocation(refetched, stale)).toBe(refetched)
  })

  it('응답을 기다리는 중에는 아무것도 고르지 않는다', () => {
    const data = allocation(85)
    expect(currentAllocation(undefined, { base: data, value: data })).toBeUndefined()
  })
})

describe('activeNavPath', () => {
  const shipper = ['/', '/quotes/new', '/quotes', '/orders', '/bookings', '/shipments']

  it.each([
    ['/', '/'],
    ['/quotes/1', '/quotes'],
    ['/quotes', '/quotes'],
    ['/quotes/new', '/quotes/new'],
    ['/orders/new', '/orders'],
    ['/bookings/3/allocations', '/bookings'],
    ['/quotesx', undefined],
  ])('%s → %s', (pathname, expected) => {
    expect(activeNavPath(pathname, shipper)).toBe(expected)
  })
})
