import type { Booking, BookingStatus, Quote, QuoteLine, QuoteStatus, ShipmentStatus } from './api'
import type { PurchaseOrderStatus } from './orders'

const CHARGE_LABELS: Record<string, string> = {
  OFR: '해상운임',
  THC: '터미널 처리비',
  BAF: '유류할증료',
  CFS: 'CFS 작업비',
  DOC: '서류 발급비',
}

const BASIS_LABELS: Record<QuoteLine['basis'], string> = {
  PER_CONTAINER: '컨테이너당',
  PER_WM: 'W/M당',
  PER_BL: 'B/L당',
}

export type AnyStatus = QuoteStatus | BookingStatus | ShipmentStatus | PurchaseOrderStatus

export const STATUS_LABELS: Record<AnyStatus, string> = {
  ISSUED: '수락 가능',
  ACCEPTED: '부킹 요청됨',
  EXPIRED: '만료',
  PENDING: '승인 대기',
  APPROVED: '승인됨',
  REJECTED: '거절됨',
  BOOKED: '선적 예약',
  DEPARTED: '운송 중',
  ARRIVED: '도착',
  CANCELLED: '취소됨',
  OPEN: '발주',
  CARGO_READY: '출고 확정',
}

export const chargeLabel = (code: string) => CHARGE_LABELS[code] ?? code
export const basisLabel = (basis: QuoteLine['basis']) => BASIS_LABELS[basis]

/** 서버가 통화 자릿수에 맞춰 보낸 금액 문자열에 천 단위 구분 기호만 넣는다(부동소수점 변환 없음). */
export function formatAmount(amount: string): string {
  const negative = amount.startsWith('-')
  const [integer, fraction] = (negative ? amount.slice(1) : amount).split('.')
  const grouped = integer.replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  return (negative ? '-' : '') + (fraction === undefined ? grouped : `${grouped}.${fraction}`)
}

export function cargoSummary(item: Pick<Quote, 'mode' | 'containers' | 'cbm' | 'weightKg'>): string {
  if (item.mode === 'FCL') return item.containers.map((c) => `${c.containerType}×${c.quantity}`).join(', ')
  return `${item.cbm} CBM, ${formatAmount(item.weightKg ?? '0')} kg`
}

/** ETD(날짜) + 운송일수. 선적의 최초 ETA와 같은 규칙이다. */
export function addDays(date: string, days: number): string {
  const d = new Date(`${date}T00:00:00Z`)
  d.setUTCDate(d.getUTCDate() + days)
  return d.toISOString().slice(0, 10)
}

const dateTime = new Intl.DateTimeFormat('ko-KR', { dateStyle: 'medium', timeStyle: 'short' })

export const formatDateTime = (instant: string) => dateTime.format(new Date(instant))

/** 서버는 UTC 날짜로 ETD를 검증하므로 최소 출항일도 UTC 기준 내일이다. */
export function tomorrowUtc(now = new Date()): string {
  return addDays(now.toISOString().slice(0, 10), 1)
}

export const modeLabel = (mode: Booking['mode']) => (mode === 'FCL' ? 'FCL 컨테이너' : 'LCL 혼재')
