import { useState, type ReactNode } from 'react'
import { Link, Navigate, Outlet, useLocation } from 'react-router'
import { activeNavPath } from './allocation'
import type { ApiError, Role, Shipment } from './api'
import { useAuth } from './auth'
import { STATUS_LABELS, type AnyStatus } from './format'
import { usePorts } from './hooks'
import { cutoffTone, fullDateTime, isDelayed, milestoneSteps, relativeTime, rescheduledFrom, stepDate } from './milestoneView'
import { DELAY_REASON_LABELS } from './milestones'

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

/** 지연 배지: 색만으로 구분하지 않도록 글자를 함께 쓴다. */
export const DelayBadge = () => <span className="status status--rejected">지연</span>

/**
 * 선적 6단계 진행선. 지나온 구간은 파란 실선, 남은 구간은 점선, 다음 단계는 빈 원, 지연은 빨간 원.
 * vertical은 운송 열·선적 상세용 세로 타임라인으로 예정/실제/사유까지 보여준다.
 */
export function Milestones({ shipment, vertical }: { shipment: Shipment; vertical?: boolean }) {
  if (shipment.status === 'CANCELLED') return <StatusBadge status="CANCELLED" />
  const steps = milestoneSteps(shipment.milestones)
  const done = steps.filter((s) => s.state === 'done').length
  const next = steps.find((s) => s.state === 'next' || s.state === 'late')
  const summary = `진행 상황: 6단계 중 ${done} 완료${next ? `, 다음 ${next.label}` : ''}`
  if (vertical) {
    return (
      <ol className="timeline" aria-label={summary}>
        {steps.map(({ milestone: m, label, state, skipped }) => {
          const from = rescheduledFrom(m)
          return (
            <li key={m.code} data-state={state}>
              <div className="step">{label} <span>{state === 'late' ? `${stepDate(m)} · 지연` : stepDate(m)}</span></div>
              {(skipped || m.late || from || m.reasonCode) && (
                <p className="meta">
                  {[skipped && '기록 없음', m.late && '최초 예정보다 늦게 완료', from && `최초 ${from}`,
                    m.reasonCode && DELAY_REASON_LABELS[m.reasonCode]].filter(Boolean).join(' · ')}
                </p>
              )}
            </li>
          )
        })}
      </ol>
    )
  }
  return (
    <div className="milestones-wrap">
      <ol className="milestones" aria-label={summary}>
        {steps.map(({ milestone: m, label, state }) => (
          <li key={m.code} data-state={state} title={`${label} ${stepDate(m)}`}>{label}</li>
        ))}
      </ol>
      {isDelayed(shipment) && <DelayBadge />}
    </div>
  )
}

/**
 * 서류·반입 마감 상자. 출항 전에 48시간 안이면 황토(임박), 지났으면 빨강, 그 밖은 조용한 회색.
 * 마감은 완료 개념이 없는 기한이라 마일스톤과 따로 보여준다(plan.md 2장).
 */
export function CutoffBox({ shipment, now = new Date() }: { shipment: Shipment; now?: Date }) {
  const items = ([['서류 마감', shipment.docCutoffAt], ['반입 마감', shipment.cargoCutoffAt]] as [string, string | null][])
    .filter((item): item is [string, string] => item[1] !== null)
  if (!items.length) return <p className="deadline deadline--later"><Icon name="clock" /><span>서류·반입 마감이 아직 정해지지 않았습니다.</span></p>
  const tones = items.map(([, at]) => cutoffTone(at, now))
  // 출항 뒤의 마감은 지난 기록일 뿐이라 경고하지 않는다
  const tone = shipment.status !== 'BOOKED' ? 'later' : tones.includes('soon') ? 'soon' : tones.every((t) => t === 'passed') ? 'passed' : 'later'
  return (
    <div className={`deadline deadline--${tone}`} role="note">
      <Icon name="clock" />
      <ul>
        {items.map(([label, at]) => (
          <li key={label}><b>{label} {fullDateTime(at).slice(5)}</b> · {relativeTime(at, now)}</li>
        ))}
      </ul>
    </div>
  )
}

export function ErrorNote({ error }: { error?: ApiError | null }) {
  if (!error) return null
  return (
    <p className="error-note" role="alert">
      <Icon name="alert" small />
      {error.message}
    </p>
  )
}

/** 불러오는 중: 실제 줄 모양의 스켈레톤. 스크린리더에는 label을 읽어 준다. */
export function Loading({ label, rows = 3 }: { label: string; rows?: number }) {
  return (
    <div className="skeleton-list" role="status" aria-busy="true">
      <span className="sr-only">{label}</span>
      {Array.from({ length: rows }, (_, i) => <span key={i} className="skeleton skeleton--row" />)}
    </div>
  )
}

const ICONS = {
  overview: <><rect x="2" y="2" width="5" height="5" rx="1" /><rect x="9" y="2" width="5" height="5" rx="1" /><rect x="2" y="9" width="5" height="5" rx="1" /><rect x="9" y="9" width="5" height="5" rx="1" /></>,
  orders: <path d="M3 2h10v12H3zM6 5h4M6 8h4M6 11h2" />,
  bookings: <path d="M2 5h12v8H2zM5 5V3h6v2" />,
  shipments: <path d="M1 10h14l-2 4H3zM4 10V6h8v4" />,
  quotes: <path d="M3 2h7l3 3v9H3zM6 8h4M6 11h4" />,
  newQuote: <path d="M3 2h7l3 3v9H3zM8 7v5M5.5 9.5h5" />,
  collapse: <path d="M10 3 5 8l5 5" strokeLinecap="round" strokeLinejoin="round" />,
  logout: <path d="M6 2H3v12h3M10 5l3 3-3 3M13 8H6" strokeLinecap="round" strokeLinejoin="round" />,
  close: <path d="m4 4 8 8M12 4l-8 8" strokeLinecap="round" />,
  alert: <><circle cx="8" cy="8" r="6.2" /><path d="M8 4.8v3.6M8 11v.1" strokeLinecap="round" /></>,
  plus: <path d="M8 3v10M3 8h10" strokeLinecap="round" />,
  clock: <><circle cx="8" cy="8" r="6.2" /><path d="M8 4.5V8l2.5 1.5" strokeLinecap="round" /></>,
  box: <path d="M2 5l6-3 6 3v6l-6 3-6-3zM2 5l6 3 6-3M8 8v6" strokeLinejoin="round" />,
}

/** 선 아이콘(16px 격자, 1.5 굵기). 장식용이라 스크린리더에서 숨긴다. */
export function Icon({ name, small }: { name: keyof typeof ICONS; small?: boolean }) {
  return (
    <svg className={`icon${small ? ' icon--sm' : ''}`} viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true">
      {ICONS[name]}
    </svg>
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

type NavItem = { to: string; label: string; icon: keyof typeof ICONS }

const NAV: Record<Role, NavItem[]> = {
  SHIPPER: [
    { to: '/', label: '개요', icon: 'overview' },
    { to: '/quotes/new', label: '견적 요청', icon: 'newQuote' },
    { to: '/quotes', label: '견적', icon: 'quotes' },
    { to: '/orders', label: '발주', icon: 'orders' },
    { to: '/bookings', label: '부킹', icon: 'bookings' },
    { to: '/shipments', label: '선적', icon: 'shipments' },
  ],
  OPERATOR: [
    { to: '/', label: '개요', icon: 'overview' },
    { to: '/orders', label: '발주', icon: 'orders' },
    { to: '/bookings', label: '부킹', icon: 'bookings' },
    { to: '/shipments', label: '선적', icon: 'shipments' },
    { to: '/quotes', label: '견적', icon: 'quotes' },
  ],
}

const COLLAPSED_KEY = 'portlite.sidebar.collapsed'

function readCollapsed() {
  try {
    return localStorage.getItem(COLLAPSED_KEY) === '1'
  } catch {
    return false
  }
}

/** 로그인한 사용자만 볼 수 있는 화면의 틀. role을 주면 해당 역할만 들어올 수 있다. */
export function AppShell({ role }: { role?: Role }) {
  const { user, expired, logout } = useAuth()
  const location = useLocation()
  const [collapsed, setCollapsed] = useState(readCollapsed)
  // 만료로 로그아웃된 경우에만 다시 로그인한 뒤 보던 화면으로 돌아간다
  if (!user) return <Navigate to="/login" replace state={expired ? { from: location.pathname + location.search } : undefined} />
  if (role && user.role !== role) return <Navigate to="/" replace />
  // 상세 화면(/quotes/1)도 상위 메뉴(견적)를 켠다. /quotes/new는 더 긴 '견적 요청'이 이긴다
  const active = activeNavPath(location.pathname, NAV[user.role].map((item) => item.to))

  function toggleCollapsed() {
    setCollapsed((value) => {
      try {
        localStorage.setItem(COLLAPSED_KEY, value ? '0' : '1')
      } catch {
        // 저장소를 못 쓰면 이번 화면에서만 접는다
      }
      return !value
    })
  }

  return (
    <div className={`shell${collapsed ? ' shell--collapsed' : ''}`}>
      <a className="skip-link" href="#main">본문으로 건너뛰기</a>
      <aside className="sidebar" aria-label="사이드바">
        <div className="brand">
          <Link to="/" className="wordmark" aria-label="PortLite 개요">
            <span className="brand-mark"><Icon name="shipments" /></span>
            <span className="brand-name" translate="no">PortLite<small>포워딩 운영</small></span>
          </Link>
          <button type="button" className="nav-toggle" aria-label={collapsed ? '사이드바 펼치기' : '사이드바 접기'}
            aria-expanded={!collapsed} onClick={toggleCollapsed}>
            <Icon name="collapse" small />
          </button>
        </div>
        <nav aria-label="주 메뉴">
          {NAV[user.role].map((item) => (
            <Link key={item.to} to={item.to} title={item.label} aria-current={item.to === active ? 'page' : undefined}>
              <Icon name={item.icon} />
              <span className="nav-label">{item.label}</span>
            </Link>
          ))}
        </nav>
        <div className="account">
          <span className="avatar" aria-hidden="true">{user.companyName.slice(0, 1)}</span>
          <span className="account-text">
            <span className="account-name">{user.companyName}</span>
            <span className="account-role">{user.role === 'OPERATOR' ? '포워더 운영자' : '화주'}</span>
          </span>
          <button type="button" className="logout" aria-label="로그아웃" title="로그아웃" onClick={logout}>
            <Icon name="logout" small />
          </button>
        </div>
      </aside>
      <main className="content" id="main" tabIndex={-1}>
        <Outlet />
      </main>
    </div>
  )
}
