import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { saveSession, type Booking, type User } from './api'
import type { AllocationRequest, BookingAllocations, NewPurchaseOrder, PurchaseOrder } from './orders'

let mock: typeof import('./orderMock')

function signIn(id: number, role: User['role']) {
  saveSession({ token: 'mock-token', user: { id, role, email: '', companyName: '' } })
}

const purchaseOrders = '/api/purchase-orders'
const booking = (id: number) => `/api/bookings/${id}/allocations`
const newOrder: NewPurchaseOrder = {
  poNumber: ' PO-2026-0018 ', supplierName: 'PortLite Parts',
  lines: [{ sku: 'TEST-01', description: '예시 품목', quantity: 10 }],
}

function put(id: number, lines: AllocationRequest['lines']) {
  return mock.orderApi<BookingAllocations>(booking(id), { method: 'PUT', body: { lines } })
}

beforeEach(async () => {
  const store = new Map<string, string>()
  vi.stubGlobal('localStorage', {
    getItem: (key: string) => store.get(key) ?? null,
    setItem: (key: string, value: string) => store.set(key, value),
    removeItem: (key: string) => store.delete(key),
  })
  vi.stubEnv('VITE_PO_DEMO', 'true')
  vi.resetModules()
  mock = await import('./orderMock')
  signIn(1, 'SHIPPER')
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
})

describe('발주 mock', () => {
  it('화주는 본인 발주를 등록하고 출고 확정하거나 취소할 수 있다', async () => {
    const order = await mock.orderApi<PurchaseOrder>(purchaseOrders, { method: 'POST', body: newOrder })
    expect(order).toMatchObject({ poNumber: 'PO-2026-0018', status: 'OPEN', lines: [{ lineNo: 1, allocatedQuantity: 0, remainingQuantity: 10 }] })
    await expect(mock.orderApi(purchaseOrders, { method: 'POST', body: newOrder })).rejects.toMatchObject({ status: 409, code: 'PO_NUMBER_DUPLICATE' })

    const path = `${purchaseOrders}/${order.id}`
    const body = { cargoReadyDate: '2026-12-05' }
    await expect(mock.orderApi(`${path}/cargo-ready`, { method: 'POST', body })).resolves.toMatchObject({ status: 'CARGO_READY', ...body })
    const cancelled = await mock.orderApi(`${path}/cancel`, { method: 'POST' })
    expect(cancelled).toMatchObject({ status: 'CANCELLED' })
    await expect(mock.orderApi(`${path}/cancel`, { method: 'POST' })).resolves.toEqual(cancelled)
    await expect(mock.orderApi(`${path}/cargo-ready`, { method: 'POST', body })).rejects.toMatchObject({ code: 'PO_CANCELLED' })
  })

  it('분할·통합의 합계를 계산하고 거절 후 잔량을 돌려준다', async () => {
    const path = `${purchaseOrders}/12`
    await expect(mock.orderApi(path)).resolves.toMatchObject({
      lines: [
        { allocatedQuantity: 90, remainingQuantity: 10, allocations: [{ bookingId: 7, shipment: { shipmentNo: 'SH-000005' } }, { bookingId: 9, shipment: null }] },
        { allocatedQuantity: 70, remainingQuantity: 230 },
      ],
    })
    await expect(mock.orderApi(booking(7))).resolves.toMatchObject({ lines: [{ poId: 12, quantity: 60 }, { poId: 14, quantity: 500 }] })
    await expect(mock.orderApi(`${path}/cancel`, { method: 'POST' })).rejects.toMatchObject({ status: 409, code: 'PO_HAS_ALLOCATIONS' })

    signIn(3, 'OPERATOR')
    await mock.bookingApi('/api/bookings/9/reject', { method: 'POST', body: { reason: '선복 부족' } })
    const order = await mock.orderApi<PurchaseOrder>(path)
    expect(order.lines[0]).toMatchObject({ allocatedQuantity: 60, remainingQuantity: 40, allocations: [{ bookingId: 7 }] })
    await expect(mock.orderApi(booking(9))).resolves.toMatchObject({ editable: false, lines: [], updatedAt: null })
  })

  it('운영자는 부킹 화주의 품목만 배정하고 마지막 변경자로 표시된다', async () => {
    await expect(mock.orderApi(`${purchaseOrders}/16`)).rejects.toMatchObject({ status: 404, code: 'PO_NOT_FOUND' })
    await expect(mock.orderApi(booking(10))).rejects.toMatchObject({ status: 404, code: 'BOOKING_NOT_FOUND' })
    signIn(3, 'OPERATOR')
    const orders = await mock.orderApi<PurchaseOrder[]>(`${purchaseOrders}?status=CARGO_READY`)
    expect(orders.map(({ shipperId }) => shipperId)).toEqual([2, 1, 1])
    await expect(mock.orderApi(purchaseOrders, { method: 'POST', body: newOrder })).rejects.toMatchObject({ status: 403 })

    await expect(put(7, [{ poLineId: 50, quantity: 1 }])).rejects.toMatchObject({ status: 422, code: 'PO_LINE_NOT_FOUND' })
    await expect(put(7, [{ poLineId: 35, quantity: 1 }])).rejects.toMatchObject({ status: 409, code: 'PO_NOT_CARGO_READY' })
    await expect(put(7, [{ poLineId: 31, quantity: 60 }, { poLineId: 40, quantity: 400 }])).resolves.toMatchObject({
      updatedBy: 3, updatedByRole: 'OPERATOR', lines: [{ poLineId: 31, quantity: 60 }, { poLineId: 40, quantity: 400 }],
    })
  })

  it('기존 배정량을 포함한 상한으로 검증하고 실패한 교체는 반영하지 않는다', async () => {
    const before = await mock.orderApi<BookingAllocations>(booking(9))
    await expect(put(9, [{ poLineId: 32, quantity: 1 }, { poLineId: 31, quantity: 41 }])).rejects.toMatchObject({
      status: 409, code: 'ALLOCATION_EXCEEDS_ORDER', message: expect.stringContaining('다른 부킹 배정 60'),
    })
    await expect(mock.orderApi(booking(9))).resolves.toEqual(before)
    await expect(put(9, [{ poLineId: 31, quantity: 40 }])).resolves.toMatchObject({ lines: [{ poLineId: 31, quantity: 40 }] })
    await expect(put(9, [])).resolves.toMatchObject({ lines: [], updatedBy: null, updatedByRole: null, updatedAt: null })
    const order = await mock.orderApi<PurchaseOrder>(`${purchaseOrders}/12`)
    expect(order.lines[0].remainingQuantity).toBe(40)
  })

  it('출항한 선적의 부킹은 읽기 전용이며 교체를 거부한다', async () => {
    await expect(mock.orderApi(booking(11))).resolves.toMatchObject({ editable: false, shipment: { status: 'DEPARTED' } })
    await expect(put(11, [])).rejects.toMatchObject({ status: 409, code: 'ALLOCATION_LOCKED' })
  })

  it('일반 모드에서는 실제 부킹의 선적 상태를 읽어 취소된 선적의 배정을 해제한다', async () => {
    vi.stubEnv('VITE_PO_DEMO', 'false')
    vi.resetModules()
    mock = await import('./orderMock')
    const shipment = { id: 3, shipmentNo: 'SH-000003', carrierBookingRef: 'PLC0000003', status: 'BOOKED' }
    const liveBooking: Booking = {
      id: 106, bookingNo: 'BK-000106', status: 'APPROVED', quoteId: 104, shipperId: 1,
      pol: 'KRPUS', pod: 'USLAX', mode: 'FCL', etd: '2026-12-10', createdAt: '2026-11-28T03:00:00Z',
      decidedAt: '2026-11-28T03:00:00Z', rejectReason: null, shipment,
    }
    const fetcher = vi.fn(() => Promise.resolve(Response.json([liveBooking])))
    vi.stubGlobal('fetch', fetcher)
    await expect(put(106, [{ poLineId: 31, quantity: 60 }])).resolves.toMatchObject({ lines: [{ quantity: 60 }] })
    expect(fetcher).toHaveBeenCalledWith('/api/bookings', expect.objectContaining({ method: 'GET' }))

    shipment.status = 'CANCELLED'
    const order = await mock.orderApi<PurchaseOrder>(`${purchaseOrders}/12`)
    expect(order.lines[0]).toMatchObject({ allocatedQuantity: 0, remainingQuantity: 100, allocations: [] })
    await expect(mock.orderApi(booking(106))).resolves.toMatchObject({ editable: false, lines: [], updatedByRole: null })
  })
})
