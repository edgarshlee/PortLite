import type { Milestone } from './milestones'

export type Role = 'SHIPPER' | 'OPERATOR'
export type Mode = 'FCL' | 'LCL'
export type QuoteStatus = 'ISSUED' | 'ACCEPTED' | 'EXPIRED'
export type BookingStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

export interface User { id: number; email: string; role: Role; companyName: string }
export interface Port { code: string; name: string; country: string; latitude: number; longitude: number }
export interface Money { currency: string; amount: string }
export interface Container { containerType: string; quantity: number }

export interface QuoteLine {
  code: string
  containerType: string | null
  portCode: string | null
  basis: 'PER_CONTAINER' | 'PER_WM' | 'PER_BL'
  unitAmount: string
  quantity: string
  currency: string
  amount: string
}

export interface Quote {
  id: number
  status: QuoteStatus
  pol: string
  pod: string
  mode: Mode
  containers: Container[]
  cbm: string | null
  weightKg: string | null
  etd: string
  transitDays: number
  validUntil: string
  createdAt: string
  acceptedAt: string | null
  lines: QuoteLine[]
  totals: Money[]
}

export interface ShipmentRef { id: number; shipmentNo: string; carrierBookingRef: string; status: string }

export interface Booking {
  id: number
  bookingNo: string
  status: BookingStatus
  quoteId: number
  shipperId: number
  pol: string
  pod: string
  mode: Mode
  etd: string
  createdAt: string
  decidedAt: string | null
  rejectReason: string | null
  shipment: ShipmentRef | null
}

export type ShipmentStatus = 'BOOKED' | 'DEPARTED' | 'ARRIVED' | 'CANCELLED'

export interface Shipment {
  id: number
  shipmentNo: string
  bookingId: number
  carrierBookingRef: string
  pol: string
  pod: string
  plannedEtd: string
  originalEta: string
  latestEta: string
  status: ShipmentStatus
  delayed: boolean
  createdAt: string
  docCutoffAt: string | null
  cargoCutoffAt: string | null
  milestones: Milestone[]
}

export interface Session { token: string; user: User }

export class ApiError extends Error {
  readonly status: number
  readonly code?: string

  constructor(status: number, message: string, code?: string) {
    super(message)
    this.status = status
    this.code = code
  }
}

const SESSION_KEY = 'portlite.session'

// shortcut: 토큰을 localStorage에 보관해 XSS에 노출될 수 있음, 운영 배포 시 HttpOnly 쿠키 + 리프레시 토큰으로 교체
export function loadSession(): Session | null {
  try {
    const raw = localStorage.getItem(SESSION_KEY)
    return raw ? (JSON.parse(raw) as Session) : null
  } catch {
    return null
  }
}

export function saveSession(session: Session | null) {
  try {
    if (session) localStorage.setItem(SESSION_KEY, JSON.stringify(session))
    else localStorage.removeItem(SESSION_KEY)
  } catch {
    // 저장소를 쓸 수 없으면 이번 탭에서만 로그인 상태를 유지한다
  }
}

/** 로그인 세션이 만료되면 AuthProvider가 받아 로그인 화면으로 보낸다. */
export const UNAUTHORIZED_EVENT = 'portlite:unauthorized'

export async function api<T>(path: string, options: { method?: string; body?: unknown } = {}): Promise<T> {
  const session = loadSession()
  const headers: Record<string, string> = {}
  if (options.body !== undefined) headers['Content-Type'] = 'application/json'
  if (session) headers.Authorization = `Bearer ${session.token}`

  let response: Response
  try {
    response = await fetch(path, {
      method: options.method ?? 'GET',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
    })
  } catch {
    throw new ApiError(0, '서버에 연결할 수 없습니다. 백엔드가 실행 중인지 확인하세요.')
  }

  if (response.status === 401 && session) {
    saveSession(null)
    window.dispatchEvent(new Event(UNAUTHORIZED_EVENT))
  }
  if (!response.ok) {
    const body = await response.json().catch(() => null)
    throw toApiError(response.status, body)
  }
  return (await response.json()) as T
}

/** 백엔드 ProblemDetail 응답을 화면에 보여줄 오류로 바꾼다. */
export function toApiError(status: number, body: unknown): ApiError {
  const problem = (body ?? {}) as { code?: unknown; detail?: unknown }
  const code = typeof problem.code === 'string' ? problem.code : undefined
  // 도메인 오류(code 있음)만 서버 문구를 그대로 쓴다. 나머지는 상태별 안내로 바꾼다.
  if (code && typeof problem.detail === 'string') return new ApiError(status, problem.detail, code)
  const fallback: Record<number, string> = {
    400: '입력값을 확인하세요.',
    401: '이메일 또는 비밀번호가 올바르지 않습니다.',
    403: '이 작업을 할 권한이 없습니다.',
    404: '요청한 항목을 찾을 수 없습니다.',
  }
  if (status === 401 && typeof problem.detail === 'string') return new ApiError(status, problem.detail)
  return new ApiError(status, fallback[status] ?? `요청을 처리하지 못했습니다(${status}). 잠시 후 다시 시도하세요.`)
}
