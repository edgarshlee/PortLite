import { api, loadSession, toApiError, type Booking, type BookingStatus, type Role, type ShipmentRef, type User } from './api'
import type {
  AllocatedLine, AllocationRequest, BookingAllocations, CargoReadyRequest, NewPurchaseOrder,
  OrderErrorCode, PoLine, PurchaseOrder, PurchaseOrderStatus,
} from './orders'

type OrderRecord = Omit<PurchaseOrder, 'lines'> & { lines: LineRecord[] }
type LineRecord = Omit<PoLine, 'allocations' | 'allocatedQuantity' | 'remainingQuantity'>
type SavedAllocation = AllocationRequest & { updatedBy: number; updatedByRole: Role; updatedAt: string }
type MockState = { orders: OrderRecord[]; allocations: Record<number, SavedAllocation>; bookings: Booking[] }

const preview = import.meta.env.DEV && import.meta.env.VITE_PO_DEMO === 'true'
const storageKey = 'portlite.po-mock.v1' + (preview ? '.demo' : '')
const createdAt = '2026-11-28T03:00:00Z'
const cargoReadyDate = '2026-12-05'

const seedOrders: OrderRecord[] = [
  {
    id: 16, shipperId: 2, poNumber: 'PO-2026-0016', supplierName: 'Suzhou Components',
    status: 'CARGO_READY', cargoReadyDate, createdAt,
    lines: [{ id: 50, lineNo: 1, sku: 'CAB-02', description: '전원 케이블', quantity: 240 }],
  },
  {
    id: 14, shipperId: 1, poNumber: 'PO-2026-0014', supplierName: 'Ningbo Home Goods',
    status: 'CARGO_READY', cargoReadyDate, createdAt,
    lines: [{ id: 40, lineNo: 1, sku: 'MUG-350', description: '머그컵 350ml', quantity: 500 }],
  },
  {
    id: 13, shipperId: 1, poNumber: 'PO-2026-0013', supplierName: 'Busan Packaging',
    status: 'OPEN', cargoReadyDate: null, createdAt,
    lines: [{ id: 35, lineNo: 1, sku: 'BOX-24', description: '포장 상자 24호', quantity: 200 }],
  },
  {
    id: 12, shipperId: 1, poNumber: 'PO-2026-0012', supplierName: 'Shenzhen Bright Electronics',
    status: 'CARGO_READY', cargoReadyDate, createdAt,
    lines: [
      { id: 31, lineNo: 1, sku: 'LED-40W', description: 'LED 패널 40W', quantity: 100 },
      { id: 32, lineNo: 2, sku: 'DRV-01', description: 'LED 드라이버', quantity: 300 },
    ],
  },
]

function fixtureBooking(id: number, shipperId: number, status: BookingStatus, shipment: ShipmentRef | null): Booking {
  return {
    id, shipperId, status, shipment, bookingNo: 'BK-' + String(id).padStart(6, '0'),
    quoteId: id, pol: 'CNSZX', pod: 'USLAX', mode: 'FCL', etd: '2026-12-10',
    createdAt, decidedAt: status === 'PENDING' ? null : createdAt, rejectReason: null,
  }
}

const seedBookings = [
  fixtureBooking(11, 1, 'APPROVED', { id: 8, shipmentNo: 'SH-000008', carrierBookingRef: 'PLC0000008', status: 'DEPARTED' }),
  fixtureBooking(10, 2, 'PENDING', null),
  fixtureBooking(9, 1, 'PENDING', null),
  fixtureBooking(7, 1, 'APPROVED', { id: 5, shipmentNo: 'SH-000005', carrierBookingRef: 'PLC0000005', status: 'BOOKED' }),
]

const seedAllocations: MockState['allocations'] = {
  7: { updatedBy: 3, updatedByRole: 'OPERATOR', updatedAt: '2026-11-28T05:10:00Z', lines: [{ poLineId: 31, quantity: 60 }, { poLineId: 40, quantity: 500 }] },
  9: { updatedBy: 1, updatedByRole: 'SHIPPER', updatedAt: createdAt, lines: [{ poLineId: 31, quantity: 30 }] },
  11: { updatedBy: 1, updatedByRole: 'SHIPPER', updatedAt: createdAt, lines: [{ poLineId: 32, quantity: 70 }] },
}

let memory: MockState = {
  orders: seedOrders,
  allocations: preview ? seedAllocations : {},
  bookings: preview ? seedBookings : [],
}

function readState(): MockState {
  try {
    const json = localStorage.getItem(storageKey)
    if (json) return JSON.parse(json) as MockState
  } catch {
    // 저장소를 쓸 수 없으면 현재 탭에서만 mock 데이터를 유지한다.
  }
  return memory
}

function writeState(state: MockState) {
  memory = state
  try {
    localStorage.setItem(storageKey, JSON.stringify(state))
  } catch {
    // 현재 탭의 mock 데이터는 위에서 갱신했다.
  }
}

function fail(status: number, code?: OrderErrorCode, detail?: string): never {
  throw toApiError(status, { code, detail })
}

function currentUser(): User {
  return loadSession()?.user ?? fail(401)
}

function visibleBookings(bookings: Booking[], user: User) {
  return bookings.filter((booking) => user.role === 'OPERATOR' || booking.shipperId === user.id)
}

function releasesAllocation(booking: Booking) {
  return booking.status === 'REJECTED' || booking.shipment?.status === 'CANCELLED'
}

function releaseClosedBookings(state: MockState, bookings: Booking[]): MockState {
  const closed = bookings.filter((booking) => releasesAllocation(booking) && state.allocations[booking.id])
  if (closed.length === 0) return state
  const allocations = { ...state.allocations }
  for (const booking of closed) delete allocations[booking.id]
  const next = { ...state, allocations }
  writeState(next)
  return next
}

function orderResponse(order: OrderRecord, state: MockState, bookings: Booking[]): PurchaseOrder {
  const sortedBookings = [...bookings].sort((a, b) => a.id - b.id)
  return {
    ...order,
    lines: order.lines.map((line) => {
      const allocations = sortedBookings.flatMap((booking) => {
        if (booking.shipperId !== order.shipperId || releasesAllocation(booking)) return []
        const allocation = state.allocations[booking.id]?.lines.find((entry) => entry.poLineId === line.id)
        if (!allocation) return []
        return [{
          bookingId: booking.id, bookingNo: booking.bookingNo, bookingStatus: booking.status,
          shipment: booking.shipment, quantity: allocation.quantity,
        }]
      })
      const allocatedQuantity = allocations.reduce((sum, allocation) => sum + allocation.quantity, 0)
      return { ...line, allocations, allocatedQuantity, remainingQuantity: line.quantity - allocatedQuantity }
    }),
  }
}

function allocationResponse(booking: Booking, state: MockState): BookingAllocations {
  const saved = releasesAllocation(booking) ? undefined : state.allocations[booking.id]
  const lines: AllocatedLine[] = state.orders
    .filter((order) => order.shipperId === booking.shipperId)
    .sort((a, b) => a.id - b.id)
    .flatMap((order) => order.lines.flatMap((line) => {
      const allocation = saved?.lines.find((entry) => entry.poLineId === line.id)
      if (!allocation) return []
      return [{
        poLineId: line.id, poId: order.id, poNumber: order.poNumber, supplierName: order.supplierName,
        lineNo: line.lineNo, sku: line.sku, description: line.description, quantity: allocation.quantity,
      }]
    }))
  return {
    bookingId: booking.id, bookingNo: booking.bookingNo, bookingStatus: booking.status, shipment: booking.shipment,
    editable: booking.status === 'PENDING' || (booking.status === 'APPROVED' && booking.shipment?.status === 'BOOKED'),
    updatedBy: lines.length ? saved?.updatedBy ?? null : null,
    updatedByRole: lines.length ? saved?.updatedByRole ?? null : null,
    updatedAt: lines.length ? saved?.updatedAt ?? null : null,
    lines,
  }
}

function validText(value: string, max: number) {
  return value.trim().length > 0 && value.length <= max
}

function createOrder(state: MockState, user: User, request: NewPurchaseOrder): PurchaseOrder {
  const poNumber = request.poNumber.trim()
  if (!validText(poNumber, 30) || !validText(request.supplierName, 100) ||
      request.lines.length < 1 || request.lines.length > 50 ||
      request.lines.some((line) => !validText(line.sku, 40) || !validText(line.description, 200) ||
        !Number.isInteger(line.quantity) || line.quantity < 1 || line.quantity > 1_000_000)) {
    fail(400)
  }
  if (state.orders.some((order) => order.shipperId === user.id && order.poNumber === poNumber)) {
    fail(409, 'PO_NUMBER_DUPLICATE', `이미 등록된 발주번호입니다: ${poNumber}`)
  }

  const orderId = Math.max(0, ...state.orders.map((order) => order.id)) + 1
  const lastLineId = Math.max(0, ...state.orders.flatMap((order) => order.lines.map((line) => line.id)))
  const order: OrderRecord = {
    id: orderId, poNumber, shipperId: user.id, supplierName: request.supplierName.trim(),
    status: 'OPEN', cargoReadyDate: null, createdAt: new Date().toISOString(),
    lines: request.lines.map((line, index) => ({
      ...line, sku: line.sku.trim(), description: line.description.trim(), id: lastLineId + index + 1, lineNo: index + 1,
    })),
  }
  writeState({ ...state, orders: [order, ...state.orders] })
  return orderResponse(order, state, [])
}

function changeOrder(state: MockState, order: OrderRecord, bookings: Booking[], action: string, body: unknown): PurchaseOrder {
  let next: OrderRecord
  if (action === 'cargo-ready') {
    const { cargoReadyDate } = (body ?? {}) as CargoReadyRequest
    const date = new Date(`${cargoReadyDate}T00:00:00Z`)
    if (!/^\d{4}-\d{2}-\d{2}$/.test(cargoReadyDate) || Number.isNaN(date.valueOf()) ||
        date.toISOString().slice(0, 10) !== cargoReadyDate) fail(400)
    if (order.status === 'CANCELLED') fail(409, 'PO_CANCELLED', '취소된 발주는 출고 확정할 수 없습니다.')
    next = { ...order, cargoReadyDate, status: 'CARGO_READY' }
  } else {
    if (order.status === 'CANCELLED') return orderResponse(order, state, bookings)
    if (orderResponse(order, state, bookings).lines.some((line) => line.allocatedQuantity > 0)) {
      fail(409, 'PO_HAS_ALLOCATIONS', '배정된 품목이 있는 발주는 취소할 수 없습니다. 먼저 부킹에서 배정을 해제하세요.')
    }
    next = { ...order, status: 'CANCELLED' }
  }
  writeState({ ...state, orders: state.orders.map((entry) => entry.id === next.id ? next : entry) })
  return orderResponse(next, state, bookings)
}

function replaceAllocation(state: MockState, booking: Booking, bookings: Booking[], user: User, request: AllocationRequest): BookingAllocations {
  const current = allocationResponse(booking, state)
  if (!current.editable) {
    fail(409, 'ALLOCATION_LOCKED', `출항했거나 취소·거절된 부킹은 배정을 바꿀 수 없습니다: ${booking.bookingNo}`)
  }

  const { lines } = request
  if (lines.length > 200 || lines.some(({ poLineId, quantity }) => !Number.isInteger(poLineId) || !Number.isInteger(quantity) || quantity < 1)) {
    fail(400)
  }
  if (new Set(lines.map((line) => line.poLineId)).size !== lines.length) {
    fail(400, 'DUPLICATE_PO_LINE', '같은 발주 품목을 두 번 배정할 수 없습니다.')
  }

  const candidates = state.orders.filter((order) => order.shipperId === booking.shipperId)
  const requested = lines.map(({ poLineId, quantity }) => {
    const order = candidates.find((candidate) => candidate.lines.some(({ id }) => id === poLineId))
    if (!order) fail(422, 'PO_LINE_NOT_FOUND', '배정할 발주 품목을 찾을 수 없습니다.')
    return { order, poLineId, quantity }
  })
  const unconfirmed = requested.find(({ order }) => order.status !== 'CARGO_READY')
  if (unconfirmed) fail(409, 'PO_NOT_CARGO_READY', `출고 확정된 발주만 배정할 수 있습니다: ${unconfirmed.order.poNumber}`)
  const otherBookings = bookings.filter(({ id }) => id !== booking.id)
  for (const { order, poLineId, quantity } of requested) {
    const line = orderResponse(order, state, otherBookings).lines.find(({ id }) => id === poLineId)!
    if (quantity > line.remainingQuantity) {
      fail(409, 'ALLOCATION_EXCEEDS_ORDER',
        `배정 수량이 발주 잔량을 넘습니다: ${order.poNumber} 라인 ${line.lineNo} (발주 ${line.quantity}, 다른 부킹 배정 ${line.allocatedQuantity}, 요청 ${quantity})`)
    }
  }

  const allocations = { ...state.allocations }
  if (lines.length) {
    allocations[booking.id] = { lines, updatedBy: user.id, updatedByRole: user.role, updatedAt: new Date().toISOString() }
  } else {
    delete allocations[booking.id]
  }
  const next = { ...state, allocations }
  writeState(next)
  return allocationResponse(booking, next)
}

type RequestOptions = Parameters<typeof api>[1]

/** 기존 부킹 API를 사용하며, 시연 모드에서만 명세의 부킹을 제공한다. */
export async function bookingApi<T>(path: string, options?: RequestOptions): Promise<T> {
  if (!preview) return api<T>(path, options)

  const user = currentUser()
  const url = new URL(path, 'http://portlite.local')
  const state = readState()
  if (url.pathname === '/api/bookings') {
    const status = url.searchParams.get('status')
    return visibleBookings(state.bookings, user).filter((booking) => !status || booking.status === status) as T
  }

  const decision = /^\/api\/bookings\/(\d+)\/(approve|reject)$/.exec(url.pathname)
  if (!decision || options?.method !== 'POST') return api<T>(path, options)
  if (user.role !== 'OPERATOR') fail(403)
  const booking = state.bookings.find(({ id }) => id === Number(decision[1]))
  if (!booking) fail(404, 'BOOKING_NOT_FOUND', '부킹을 찾을 수 없습니다.')
  if (booking.status !== 'PENDING') fail(409)

  const approved = decision[2] === 'approve'
  const next: Booking = {
    ...booking, status: approved ? 'APPROVED' : 'REJECTED', decidedAt: new Date().toISOString(),
    shipment: approved ? { id: booking.id, shipmentNo: 'SH-' + booking.bookingNo.slice(3), carrierBookingRef: 'PLC' + booking.bookingNo.slice(3), status: 'BOOKED' } : null,
    rejectReason: approved ? null : (options.body as { reason: string }).reason,
  }
  const allocations = { ...state.allocations }
  if (!approved) delete allocations[booking.id]
  writeState({ ...state, allocations, bookings: state.bookings.map((entry) => entry.id === next.id ? next : entry) })
  return next as T
}

/** F6에서 화면의 요청 경로와 본문을 그대로 두고 api로 교체할 transport. */
export async function orderApi<T>(path: string, { method = 'GET', body }: RequestOptions = {}): Promise<T> {
  const user = currentUser()
  const url = new URL(path, 'http://portlite.local')
  const allocation = /^\/api\/bookings\/(\d+)\/allocations$/.exec(url.pathname)
  if (allocation) {
    const bookings = visibleBookings(await bookingApi<Booking[]>('/api/bookings'), user)
    const booking = bookings.find(({ id }) => id === Number(allocation[1]))
    if (!booking) fail(404, 'BOOKING_NOT_FOUND', '부킹을 찾을 수 없습니다.')
    const state = releaseClosedBookings(readState(), bookings)
    return (method === 'PUT'
      ? replaceAllocation(state, booking, bookings, user, body as AllocationRequest)
      : allocationResponse(booking, state)) as T
  }

  if (method !== 'GET' && user.role !== 'SHIPPER') fail(403)
  if (url.pathname === '/api/purchase-orders' && method === 'POST') {
    return createOrder(readState(), user, body as NewPurchaseOrder) as T
  }

  const bookings = Object.keys(readState().allocations).length
    ? visibleBookings(await bookingApi<Booking[]>('/api/bookings'), user)
    : []
  const state = releaseClosedBookings(readState(), bookings)
  const orders = state.orders.filter((order) => user.role === 'OPERATOR' || order.shipperId === user.id)
  if (url.pathname === '/api/purchase-orders') {
    const status = url.searchParams.get('status') as PurchaseOrderStatus | null
    return orders.filter((order) => !status || order.status === status).map((order) => orderResponse(order, state, bookings)) as T
  }

  const match = /^\/api\/purchase-orders\/(\d+)(?:\/(cargo-ready|cancel))?$/.exec(url.pathname)
  const order = orders.find(({ id }) => id === Number(match?.[1]))
  if (!match || !order) fail(404, 'PO_NOT_FOUND', '발주를 찾을 수 없습니다.')
  return (method === 'POST' && match[2]
    ? changeOrder(state, order, bookings, match[2], body)
    : orderResponse(order, state, bookings)) as T
}
