import type { ReactNode } from 'react'
import { Link, Navigate, NavLink, Outlet, useLocation } from 'react-router'
import type { ApiError, Role, ShipmentStatus } from './api'
import { useAuth } from './auth'
import { STATUS_LABELS, type AnyStatus } from './format'
import { usePorts } from './hooks'

/**
 * 항로 표기. 목록에서는 회색 선으로 조용히, 견적 상세(large)에서는 신호 주황으로 그어
 * 화면에서 가장 먼저 읽히게 한다.
 */
export function Lane({ pol, pod, days, size = 'small' }: { pol: string; pod: string; days?: number; size?: 'small' | 'large' }) {
  const ports = usePorts()
  const name = (code: string) => ports.get(code)?.name
  return (
    <div className={`lane lane--${size}`} aria-label={`${name(pol) ?? pol}에서 ${name(pod) ?? pod}까지${days ? `, 운송 ${days}일` : ''}`}>
      <span className="lane-port">
        <span className="lane-code">{pol}</span>
        {size === 'large' && <span className="lane-name">{name(pol)}</span>}
      </span>
      <span className="lane-track" aria-hidden="true">
        {days !== undefined && <span className="lane-days">{days}일</span>}
      </span>
      <span className="lane-port lane-port--end">
        <span className="lane-code">{pod}</span>
        {size === 'large' && <span className="lane-name">{name(pod)}</span>}
      </span>
    </div>
  )
}

/** 상태는 색 점과 글자로 보여준다. 색만으로 구분하지 않도록 글자를 항상 함께 쓴다. */
export function StatusBadge({ status }: { status: AnyStatus }) {
  return <span className={`status status--${status.toLowerCase()}`}>{STATUS_LABELS[status]}</span>
}

const STOPS: { key: ShipmentStatus; label: string }[] = [
  { key: 'BOOKED', label: '예약' },
  { key: 'DEPARTED', label: '출항' },
  { key: 'ARRIVED', label: '도착' },
]

/** 선적 진행선. 지나온 구간은 진하게, 지금 향하고 있는 구간 하나만 신호 주황으로 그린다. */
export function Milestones({ status, delayed }: { status: ShipmentStatus; delayed?: boolean }) {
  if (status === 'CANCELLED') return <StatusBadge status="CANCELLED" />
  const reached = STOPS.findIndex((stop) => stop.key === status)
  return (
    <div className="milestones-wrap">
      <ol className="milestones" aria-label={`진행 상황: ${STATUS_LABELS[status]}`}>
        {STOPS.map((stop, index) => (
          <li key={stop.key} data-state={index <= reached ? 'done' : index === reached + 1 ? 'next' : 'todo'}>
            {stop.label}
          </li>
        ))}
      </ol>
      {delayed && <span className="status status--rejected">지연</span>}
    </div>
  )
}

export function ErrorNote({ error }: { error?: ApiError | null }) {
  if (!error) return null
  return (
    <p className="error-note" role="alert">
      {error.message}
    </p>
  )
}

export function PageHeader({ title, description, children }: { title: string; description?: string; children?: ReactNode }) {
  return (
    <header className="page-header">
      <div>
        <h1>{title}</h1>
        {description && <p className="page-description">{description}</p>}
      </div>
      {children && <div className="page-actions">{children}</div>}
    </header>
  )
}

const NAV: Record<Role, { to: string; label: string }[]> = {
  SHIPPER: [
    { to: '/', label: '개요' },
    { to: '/quotes/new', label: '견적 요청' },
    { to: '/quotes', label: '견적' },
    { to: '/orders', label: '발주' },
    { to: '/bookings', label: '부킹' },
    { to: '/shipments', label: '선적' },
  ],
  OPERATOR: [
    { to: '/', label: '개요' },
    { to: '/orders', label: '발주' },
    { to: '/bookings', label: '부킹' },
    { to: '/shipments', label: '선적' },
    { to: '/quotes', label: '견적' },
  ],
}

/** 로그인한 사용자만 볼 수 있는 화면의 틀. role을 주면 해당 역할만 들어올 수 있다. */
export function AppShell({ role }: { role?: Role }) {
  const { user, expired, logout } = useAuth()
  const location = useLocation()
  // 만료로 로그아웃된 경우에만 다시 로그인한 뒤 보던 화면으로 돌아간다
  if (!user) return <Navigate to="/login" replace state={expired ? { from: location.pathname + location.search } : undefined} />
  if (role && user.role !== role) return <Navigate to="/" replace />

  return (
    <div className="shell">
      <aside className="sidebar">
        <Link to="/" className="wordmark">
          PortLite
        </Link>
        <nav aria-label="주 메뉴">
          {NAV[user.role].map((item) => (
            <NavLink key={item.to} to={item.to} end={item.to !== '/orders' && item.to !== '/bookings'}>
              {item.label}
            </NavLink>
          ))}
        </nav>
        <div className="account">
          <span className="account-name">{user.companyName}</span>
          <span className="account-role">{user.role === 'OPERATOR' ? '포워더 운영자' : '화주'}</span>
          <button type="button" className="text-button" onClick={logout}>
            로그아웃
          </button>
        </div>
      </aside>
      <main className="content">
        <Outlet />
      </main>
    </div>
  )
}
