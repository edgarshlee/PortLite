import type { Booking, Quote, Shipment } from './api'
import { isDelayed } from './milestoneView'

const HOUR = 60 * 60 * 1000

/** 수락 기한이 이 시간 안에 끝나는 견적을 "곧 만료"로 본다. */
export const EXPIRING_WINDOW_HOURS = 48

export interface Overview {
  openQuotes: Quote[]
  expiringQuotes: Quote[]
  pendingBookings: Booking[]
  decidedLastDay: Booking[]
  activeShipments: Shipment[]
  delayedShipments: Shipment[]
  arrivedShipments: Shipment[]
}

/** 개요 화면의 숫자. 이미 받은 목록에서만 계산하고 새 값을 만들지 않는다. */
export function summarize(quotes: Quote[], bookings: Booking[], shipments: Shipment[], now = new Date()): Overview {
  const t = now.getTime()
  const openQuotes = quotes.filter((q) => q.status === 'ISSUED')
  const activeShipments = shipments.filter((s) => s.status === 'BOOKED' || s.status === 'DEPARTED')
  return {
    openQuotes,
    expiringQuotes: openQuotes
      .filter((q) => new Date(q.validUntil).getTime() - t <= EXPIRING_WINDOW_HOURS * HOUR)
      .sort((a, b) => a.validUntil.localeCompare(b.validUntil)),
    pendingBookings: bookings.filter((b) => b.status === 'PENDING'),
    decidedLastDay: bookings.filter((b) => b.decidedAt && t - new Date(b.decidedAt).getTime() <= 24 * HOUR),
    activeShipments,
    delayedShipments: activeShipments.filter(isDelayed),
    arrivedShipments: shipments.filter((s) => s.status === 'ARRIVED'),
  }
}

/** "31시간 남음", "3일 남음" */
export function timeLeft(until: string, now = new Date()): string {
  const hours = Math.max(0, Math.floor((new Date(until).getTime() - now.getTime()) / HOUR))
  return hours < 48 ? `${hours}시간 남음` : `${Math.floor(hours / 24)}일 남음`
}
