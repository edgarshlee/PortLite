import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { api, type ApiError, type Booking, type Quote } from '../api'
import { useAuth } from '../auth'
import { ErrorNote, Lane, PageHeader, StatusBadge } from '../components'
import { addDays, basisLabel, cargoSummary, chargeLabel, formatAmount, formatDateTime, modeLabel } from '../format'
import { useApi } from '../hooks'

export function QuoteDetailPage() {
  const { id } = useParams()
  const { user } = useAuth()
  const navigate = useNavigate()
  const { data: quote, error } = useApi<Quote>(`/api/quotes/${id}`)
  const [actionError, setActionError] = useState<ApiError | null>(null)
  const [busy, setBusy] = useState(false)

  if (error) return <ErrorNote error={error} />
  if (!quote) return <p className="muted">견적을 불러오는 중입니다.</p>

  async function requestBooking() {
    setBusy(true)
    setActionError(null)
    try {
      const booking = await api<Booking>('/api/bookings', { method: 'POST', body: { quoteId: quote!.id } })
      navigate('/bookings', { state: { notice: `부킹 ${booking.bookingNo}을 요청했습니다. 운영자가 승인하면 선적이 예약됩니다.` } })
    } catch (e) {
      setActionError(e as ApiError)
      setBusy(false)
    }
  }

  return (
    <>
      <PageHeader title={`견적 #${quote.id}`}>
        <StatusBadge status={quote.status} />
      </PageHeader>

      <section className="panel quote-head">
        <Lane pol={quote.pol} pod={quote.pod} days={quote.transitDays} size="large" />
        <dl className="facts">
          <div>
            <dt>출항 예정</dt>
            <dd>{quote.etd}</dd>
          </div>
          <div>
            <dt>도착 예상</dt>
            <dd>{addDays(quote.etd, quote.transitDays)}</dd>
          </div>
          <div>
            <dt>{modeLabel(quote.mode)}</dt>
            <dd>{cargoSummary(quote)}</dd>
          </div>
          <div>
            <dt>수락 기한</dt>
            <dd>{formatDateTime(quote.validUntil)}</dd>
          </div>
        </dl>
      </section>

      <section className="panel" aria-labelledby="charges-title">
        <h2 id="charges-title">비용 내역</h2>
        <div className="table-scroll">
          <table className="table">
            <thead>
              <tr>
                <th scope="col">항목</th>
                <th scope="col">기준</th>
                <th scope="col" className="num">
                  단가
                </th>
                <th scope="col" className="num">
                  수량
                </th>
                <th scope="col" className="num">
                  금액
                </th>
              </tr>
            </thead>
            <tbody>
              {quote.lines.map((line, index) => (
                <tr key={index}>
                  <td>
                    {chargeLabel(line.code)}
                    {(line.containerType || line.portCode) && (
                      <span className="muted"> {[line.containerType, line.portCode].filter(Boolean).join(', ')}</span>
                    )}
                  </td>
                  <td>{basisLabel(line.basis)}</td>
                  <td className="num">
                    {line.currency} {formatAmount(line.unitAmount)}
                  </td>
                  <td className="num">{line.quantity}</td>
                  <td className="num">
                    {line.currency} {formatAmount(line.amount)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <div className="totals">
          <ul aria-label="통화별 합계">
            {quote.totals.map((total) => (
              <li key={total.currency}>
                <span className="totals-currency">{total.currency}</span>
                <span className="totals-amount">{formatAmount(total.amount)}</span>
              </li>
            ))}
          </ul>
          <p className="muted">통화별 합계입니다. 환율 환산은 하지 않습니다.</p>
        </div>
      </section>

      <QuoteAction quote={quote} canAccept={user?.role === 'SHIPPER'} busy={busy} onAccept={requestBooking} />
      <ErrorNote error={actionError} />
    </>
  )
}

function QuoteAction({ quote, canAccept, busy, onAccept }: { quote: Quote; canAccept: boolean; busy: boolean; onAccept: () => void }) {
  if (quote.status === 'ACCEPTED') {
    return (
      <p className="next-step">
        이 견적으로 부킹을 요청했습니다. <Link to="/bookings">부킹 보기</Link>
      </p>
    )
  }
  if (quote.status === 'EXPIRED') {
    return (
      <p className="next-step">
        수락 기한이 지났습니다. {canAccept && <Link to="/quotes/new">새 견적 받기</Link>}
      </p>
    )
  }
  if (!canAccept) return <p className="next-step muted">화주가 수락하면 부킹 승인 대기 목록에 올라옵니다.</p>
  return (
    <div className="next-step">
      <button type="button" className="button button--primary" disabled={busy} onClick={onAccept}>
        이 견적으로 부킹 요청
      </button>
      <span className="muted">{formatDateTime(quote.validUntil)}까지 요청할 수 있습니다.</span>
    </div>
  )
}
