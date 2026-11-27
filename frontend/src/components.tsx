import type { ReactNode } from 'react'
import { Link, Navigate, NavLink, Outlet, useLocation } from 'react-router'
import type { ApiError, BookingStatus, QuoteStatus, Role } from './api'
import { useAuth } from './auth'
import { STATUS_LABELS } from './format'
import { usePorts } from './hooks'

/** 항로 표기. 출발항 → 도착항을 하나의 선으로 잇는다. large는 견적 상세의 머리글. */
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

export function StatusBadge({ status }: { status: QuoteStatus | BookingStatus }) {
  return <span className={`badge badge--${status.toLowerCase()}`}>{STATUS_LABELS[status]}</span>
}

export function ErrorNote({ error }: { error?: ApiError | null }) {
  if (!error) return null
  return (
    <p className="error-note" role="alert">
      {error.message}
    </p>
  )
}

export function PageHeader({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <header className="page-header">
      <h1>{title}</h1>
      {children}
    </header>
  )
}

/** 화주는 견적부터, 운영자는 승인 대기 부킹부터 시작한다. */
export function Home() {
  const { user } = useAuth()
  if (!user) return <Navigate to="/login" replace />
  return <Navigate to={user.role === 'OPERATOR' ? '/bookings?status=PENDING' : '/quotes'} replace />
}

const NAV: Record<Role, { to: string; label: string }[]> = {
  SHIPPER: [
    { to: '/quotes/new', label: '견적 요청' },
    { to: '/quotes', label: '견적' },
    { to: '/bookings', label: '부킹' },
  ],
  OPERATOR: [
    { to: '/bookings', label: '부킹' },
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
      <header className="topbar">
        <Link to="/" className="wordmark">
          PortLite
        </Link>
        <nav aria-label="주 메뉴">
          {NAV[user.role].map((item) => (
            <NavLink key={item.to} to={item.to} end>
              {item.label}
            </NavLink>
          ))}
        </nav>
        <div className="account">
          <span>
            {user.companyName}
            <span className="account-role">{user.role === 'OPERATOR' ? '운영자' : '화주'}</span>
          </span>
          <button type="button" className="button button--quiet" onClick={logout}>
            로그아웃
          </button>
        </div>
      </header>
      <main className="content">
        <Outlet />
      </main>
    </div>
  )
}
