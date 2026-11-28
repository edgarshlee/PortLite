import type { Booking } from './api'
import type { BookingAllocations, PurchaseOrder } from './orders'

const count = (n: number) => n.toLocaleString('ko-KR')

/**
 * 배정 편집 표의 한 줄.
 * - others·limit은 발주 조회 시점의 "다른 부킹" 배정분으로 계산한다(이 부킹 저장으로 바뀌지 않는다).
 * - saved는 마지막 저장 응답(allocation)의 수량이다. 변경 여부는 항상 saved와 비교한다.
 */
export function allocationRows(orders: PurchaseOrder[], allocation: BookingAllocations, draft: Record<number, string>) {
  return orders.flatMap((order) => order.lines.map((line) => {
    const atLoad = line.allocations.find(({ bookingId }) => bookingId === allocation.bookingId)?.quantity ?? 0
    const others = line.allocatedQuantity - atLoad
    const limit = line.quantity - others
    const saved = allocation.lines.find(({ poLineId }) => poLineId === line.id)?.quantity ?? 0
    const value = draft[line.id] ?? ''
    const quantity = value === '' ? 0 : Number(value)
    const notNumber = value !== '' && !/^\d+$/.test(value)
    const invalid = notNumber || quantity > limit
    const message = notNumber ? '숫자만 넣을 수 있습니다.' : `${count(limit)} 이하로 줄이세요.`
    return { order, line, others, limit, saved, value, quantity, invalid, message, changed: quantity !== saved }
  }))
}

/** 저장·잠금으로 갱신한 배정(latest)은 그것을 만든 응답(base)이 지금 응답일 때만 쓴다.
 *  부킹을 오가며 새로 받은 응답이 오면 예전 latest는 버려진다. */
export function currentAllocation(
  data: BookingAllocations | undefined,
  latest: { base: BookingAllocations; value: BookingAllocations } | null,
): BookingAllocations | undefined {
  return latest && latest.base === data ? latest.value : data
}

/** 목록 응답이 오래됐어도 지금 보고 있는 부킹은 배정 응답의 최신 상태·선적을 쓴다(모든 패널이 같은 상태를 보이게). */
export function withLatestStatus(bookings: Booking[], allocation: BookingAllocations): Booking[] {
  return bookings.map((b) => (b.id === allocation.bookingId
    ? { ...b, status: allocation.bookingStatus, shipment: allocation.shipment }
    : b))
}

/** 현재 경로에 맞는 메뉴 하나: 경로와 같거나 가장 긴 접두 경로. '/'는 정확히 같을 때만. */
export function activeNavPath(pathname: string, paths: string[]): string | undefined {
  return paths
    .filter((to) => pathname === to || (to !== '/' && pathname.startsWith(`${to}/`)))
    .sort((a, b) => b.length - a.length)[0]
}
