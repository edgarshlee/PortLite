import { useState, type FormEvent } from 'react'
import { Link, useLocation, useSearchParams } from 'react-router'
import { api, type ApiError, type Booking, type BookingStatus } from '../api'
import { useAuth } from '../auth'
import { ErrorNote, Lane, Loading, PageHeader, StatusBadge } from '../components'
import { formatDateTime, STATUS_LABELS } from '../format'
import { useApi } from '../hooks'

const FILTERS: (BookingStatus | null)[] = ['PENDING', 'APPROVED', 'REJECTED', null]

export function BookingListPage() {
  const { user } = useAuth()
  const isOperator = user?.role === 'OPERATOR'
  const [params, setParams] = useSearchParams()
  const status = params.get('status') as BookingStatus | null
  const { data: bookings, error, loading, reload } = useApi<Booking[]>(`/api/bookings${status ? `?status=${status}` : ''}`)
  const [notice, setNotice] = useState<string | null>((useLocation().state as { notice?: string } | null)?.notice ?? null)
  const [actionError, setActionError] = useState<ApiError | null>(null)
  const [rejecting, setRejecting] = useState<number | null>(null)
  const [busyId, setBusyId] = useState<number | null>(null)

  async function decide(booking: Booking, action: 'approve' | 'reject', reason?: string) {
    setBusyId(booking.id)
    setActionError(null)
    try {
      const result = await api<Booking>(`/api/bookings/${booking.id}/${action}`, {
        method: 'POST',
        body: action === 'reject' ? { reason } : undefined,
      })
      setNotice(
        action === 'approve'
          ? `${result.bookingNo}을 승인했습니다. 선적 ${result.shipment?.shipmentNo}이 예약되었습니다.`
          : `${result.bookingNo}을 거절했습니다.`,
      )
      setRejecting(null)
      reload()
    } catch (e) {
      setActionError(e as ApiError)
    } finally {
      setBusyId(null)
    }
  }

  return (
    <>
      <PageHeader title={isOperator ? '부킹 처리' : '내 부킹'} />

      <nav className="filters" aria-label="상태별 보기">
        {FILTERS.map((value) => (
          <button
            key={value ?? 'ALL'}
            type="button"
            aria-pressed={status === value}
            onClick={() => setParams(value ? { status: value } : {})}
          >
            {value ? STATUS_LABELS[value] : '전체'}
          </button>
        ))}
      </nav>

      {notice && (
        <p className="notice" role="status">
          {notice}
        </p>
      )}
      <ErrorNote error={error ?? actionError} />
      {loading && <Loading label="부킹을 불러오는 중입니다." />}

      {bookings?.length === 0 && (
        <p className="empty">
          {status === 'PENDING' && isOperator
            ? '승인을 기다리는 부킹이 없습니다.'
            : isOperator
              ? '해당하는 부킹이 없습니다.'
              : '부킹이 없습니다. 받은 견적에서 부킹을 요청할 수 있습니다.'}
        </p>
      )}

      {bookings && bookings.length > 0 && (
        <div className="panel table-scroll">
          <table className="table">
            <thead>
              <tr>
                <th scope="col">부킹</th>
                <th scope="col">항로</th>
                <th scope="col">방식</th>
                <th scope="col">출항 예정</th>
                <th scope="col">요청 시각</th>
                <th scope="col">상태</th>
                <th scope="col">선적</th>
                <th scope="col">품목</th>
                {isOperator && <th scope="col">처리</th>}
              </tr>
            </thead>
            <tbody>
              {bookings.map((booking) => (
                <BookingRow
                  key={booking.id}
                  booking={booking}
                  isOperator={isOperator}
                  busy={busyId === booking.id}
                  rejecting={rejecting === booking.id}
                  onApprove={() => void decide(booking, 'approve')}
                  onStartReject={() => setRejecting(booking.id)}
                  onCancelReject={() => setRejecting(null)}
                  onReject={(reason) => void decide(booking, 'reject', reason)}
                />
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  )
}

interface RowProps {
  booking: Booking
  isOperator: boolean
  busy: boolean
  rejecting: boolean
  onApprove: () => void
  onStartReject: () => void
  onCancelReject: () => void
  onReject: (reason: string) => void
}

function BookingRow({ booking, isOperator, busy, rejecting, onApprove, onStartReject, onCancelReject, onReject }: RowProps) {
  const [reason, setReason] = useState('')

  function submitReject(event: FormEvent) {
    event.preventDefault()
    onReject(reason.trim())
  }

  return (
    <>
      <tr>
        <td>
          <strong>{booking.bookingNo}</strong>
          <div>
            <Link className="meta" to={`/quotes/${booking.quoteId}`}>
              견적 #{booking.quoteId}
            </Link>
          </div>
        </td>
        <td>
          <Lane pol={booking.pol} pod={booking.pod} />
        </td>
        <td>{booking.mode}</td>
        <td>{booking.etd}</td>
        <td>{formatDateTime(booking.createdAt)}</td>
        <td>
          <StatusBadge status={booking.status} />
          {booking.rejectReason && <div className="meta">{booking.rejectReason}</div>}
        </td>
        <td>
          {booking.shipment ? (
            <>
              {booking.shipment.shipmentNo}
              <div className="meta">선사 참조 {booking.shipment.carrierBookingRef}</div>
            </>
          ) : (
            <span className="meta">없음</span>
          )}
        </td>
        <td><Link to={`/bookings/${booking.id}/allocations`}>품목 배정</Link></td>
        {isOperator && (
          <td>
            {booking.status === 'PENDING' && !rejecting && (
              <div className="row-actions">
                <button type="button" className="button button--primary" disabled={busy} onClick={onApprove}>
                  승인
                </button>
                <button type="button" className="button button--quiet" disabled={busy} onClick={onStartReject}>
                  거절
                </button>
              </div>
            )}
          </td>
        )}
      </tr>
      {rejecting && (
        <tr className="reject-row">
          <td colSpan={9}>
            <form className="reject-form" onSubmit={submitReject}>
              <label className="field">
                <span>{booking.bookingNo} 거절 사유</span>
                <input autoFocus required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="예: 요청 출항일 선복 부족" />
              </label>
              <button className="button button--danger" disabled={busy || reason.trim() === ''}>
                거절
              </button>
              <button type="button" className="button button--quiet" onClick={onCancelReject}>
                취소
              </button>
            </form>
          </td>
        </tr>
      )}
    </>
  )
}
