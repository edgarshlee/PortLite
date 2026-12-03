import { Link } from 'react-router'
import type { Booking, Quote, Shipment } from '../api'
import { useAuth } from '../auth'
import { DelayBadge, ErrorNote, Lane, Loading, Milestones, PageHeader, StatusBadge } from '../components'
import { formatAmount, formatDateTime } from '../format'
import { useApi } from '../hooks'
import { isDelayed } from '../milestoneView'
import { EXPIRING_WINDOW_HOURS, summarize, timeLeft, type Overview } from '../overview'

/** 첫 화면. 처리할 일과 문제가 있는 건을 숫자로 먼저 보여주고, 바로 아래에 해당 건을 나열한다. */
export function OverviewPage() {
  const { user } = useAuth()
  const quotes = useApi<Quote[]>('/api/quotes')
  const bookings = useApi<Booking[]>('/api/bookings')
  const shipments = useApi<Shipment[]>('/api/shipments')
  const error = quotes.error ?? bookings.error ?? shipments.error

  if (error) return <ErrorNote error={error} />
  if (!quotes.data || !bookings.data || !shipments.data) return <Loading label="개요를 불러오는 중입니다." rows={4} />

  const overview = summarize(quotes.data, bookings.data, shipments.data)
  const isOperator = user?.role === 'OPERATOR'

  return (
    <>
      <PageHeader title="개요" description={user?.companyName}>
        {!isOperator && (
          <Link className="button button--primary" to="/quotes/new">
            견적 요청
          </Link>
        )}
      </PageHeader>
      {isOperator ? <OperatorOverview overview={overview} /> : <ShipperOverview overview={overview} />}
    </>
  )
}

function Stat({ label, value, to, note, alert, lead }: { label: string; value: number; to: string; note?: string; alert?: boolean; lead?: boolean }) {
  return (
    <Link to={to} className={`stat${lead ? ' stat--lead' : ''}`}>
      <span className="stat-label">{label}</span>
      <span className="stat-value">{value}</span>
      {note && <span className={`stat-note${alert ? ' stat-note--alert' : ''}`}>{note}</span>}
    </Link>
  )
}

function ShipperOverview({ overview: o }: { overview: Overview }) {
  return (
    <>
      <section className="stats" aria-label="요약">
        <Stat
          label="수락 가능한 견적"
          value={o.openQuotes.length}
          to="/quotes"
          note={o.expiringQuotes.length ? `${o.expiringQuotes.length}건 ${EXPIRING_WINDOW_HOURS}시간 안에 만료` : '곧 만료되는 견적 없음'}
          alert={o.expiringQuotes.length > 0}
          lead
        />
        <Stat label="승인 대기 부킹" value={o.pendingBookings.length} to="/bookings?status=PENDING" note="운영자 승인 후 선적 예약" />
        <Stat
          label="진행 중인 선적"
          value={o.activeShipments.length}
          to="/shipments"
          note={o.delayedShipments.length ? `${o.delayedShipments.length}건 지연` : '지연 없음'}
          alert={o.delayedShipments.length > 0}
        />
        <Stat label="도착한 선적" value={o.arrivedShipments.length} to="/shipments" />
      </section>

      <div className="overview-grid">
        <ActiveShipments shipments={o.activeShipments} />
        <section className="panel" aria-labelledby="expiring-title">
          <h2 id="expiring-title">곧 만료되는 견적</h2>
          {o.expiringQuotes.length === 0 ? (
            <p className="meta">{EXPIRING_WINDOW_HOURS}시간 안에 수락 기한이 끝나는 견적이 없습니다.</p>
          ) : (
            <ul className="list">
              {o.expiringQuotes.map((quote) => (
                <li key={quote.id}>
                  <Link to={`/quotes/${quote.id}`} className="list-row">
                    <Lane pol={quote.pol} pod={quote.pod} />
                    <span className="list-meta">
                      <span className="status status--rejected">{timeLeft(quote.validUntil)}</span>
                      <span className="meta">
                        {quote.totals.map((t) => `${t.currency} ${formatAmount(t.amount)}`).join(' + ')}
                      </span>
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </section>
      </div>
    </>
  )
}

function OperatorOverview({ overview: o }: { overview: Overview }) {
  const pending = o.pendingBookings.slice(0, 6)
  return (
    <>
      <section className="stats" aria-label="요약">
        <Stat label="승인 대기 부킹" value={o.pendingBookings.length} to="/bookings?status=PENDING" note={o.pendingBookings.length ? '승인 또는 거절 필요' : '처리할 부킹 없음'} lead />
        <Stat label="최근 24시간 처리" value={o.decidedLastDay.length} to="/bookings" note="승인과 거절 합계" />
        <Stat
          label="진행 중인 선적"
          value={o.activeShipments.length}
          to="/shipments"
          note={o.delayedShipments.length ? `${o.delayedShipments.length}건 지연` : '지연 없음'}
          alert={o.delayedShipments.length > 0}
        />
        <Stat label="도착한 선적" value={o.arrivedShipments.length} to="/shipments" />
      </section>

      <div className="overview-grid">
        <section className="panel" aria-labelledby="pending-title">
          <div className="panel-head">
            <h2 id="pending-title">승인 대기</h2>
            {o.pendingBookings.length > pending.length && <Link to="/bookings?status=PENDING">전체 {o.pendingBookings.length}건 보기</Link>}
          </div>
          {pending.length === 0 ? (
            <p className="meta">승인을 기다리는 부킹이 없습니다.</p>
          ) : (
            <ul className="list">
              {pending.map((booking) => (
                <li key={booking.id}>
                  <Link to="/bookings?status=PENDING" className="list-row">
                    <span>
                      <span className="strong">{booking.bookingNo}</span>
                      <span className="meta"> {booking.mode}, 출항 {booking.etd}</span>
                    </span>
                    <Lane pol={booking.pol} pod={booking.pod} />
                    <span className="meta">{formatDateTime(booking.createdAt)} 요청</span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </section>
        <ActiveShipments shipments={o.activeShipments} compact />
      </div>
    </>
  )
}

function ActiveShipments({ shipments, compact }: { shipments: Shipment[]; compact?: boolean }) {
  const shown = shipments.slice(0, 6)
  return (
    <section className="panel" aria-labelledby="active-title">
      <div className="panel-head">
        <h2 id="active-title">진행 중인 선적</h2>
        {shipments.length > 0 && <Link to="/shipments">전체 보기</Link>}
      </div>
      {shown.length === 0 ? (
        <p className="meta">진행 중인 선적이 없습니다. 부킹이 승인되면 예약된 선적이 여기에 나타납니다.</p>
      ) : (
        <ul className="list">
          {shown.map((shipment) => (
            <li key={shipment.id} className={`shipment-row${compact ? ' shipment-row--compact' : ''}`}>
              <span>
                <Link className="strong" to={`/shipments/${shipment.id}`}>{shipment.shipmentNo}</Link>
                <span className="meta"> 도착 예정 {shipment.latestEta.slice(0, 10)}</span>
              </span>
              <Lane pol={shipment.pol} pod={shipment.pod} />
              {compact ? <span className="milestones-wrap"><StatusBadge status={shipment.status} />{isDelayed(shipment) && <DelayBadge />}</span> : <Milestones shipment={shipment} />}
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
