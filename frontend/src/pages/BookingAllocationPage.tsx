import { useState, type FormEvent } from 'react'
import { Link, useParams } from 'react-router'
import { api, type ApiError, type Booking } from '../api'
import { ErrorNote, PageHeader, StatusBadge } from '../components'
import { formatDateTime, STATUS_LABELS, type AnyStatus } from '../format'
import { useApi } from '../hooks'
import type { AllocationRequest, BookingAllocations, PurchaseOrder } from '../orders'

export function BookingAllocationPage() {
  const { id } = useParams()
  const { data, error, loading } = useApi<BookingAllocations>(`/api/bookings/${id}/allocations`)
  if (data) return <BookingAllocation key={data.bookingId} initial={data} />
  return (
    <>
      <PageHeader title="품목 배정"><Link className="button button--quiet" to="/bookings">부킹 목록</Link></PageHeader>
      {loading && <p className="empty" role="status">품목 배정을 불러오는 중입니다.</p>}
      <ErrorNote error={error} />
    </>
  )
}

function BookingAllocation({ initial }: { initial: BookingAllocations }) {
  const [allocation, setAllocation] = useState(initial)
  const [lockedError, setLockedError] = useState<ApiError | null>(null)

  async function showLockedAllocation(error: ApiError) {
    setLockedError(error)
    try {
      setAllocation(await api<BookingAllocations>(`/api/bookings/${allocation.bookingId}/allocations`))
    } catch {
      // 최신 상태를 조회하지 못해도 서버가 알려준 편집 잠금 사유를 유지한다.
    }
  }

  return (
    <>
      <PageHeader title="품목 배정" description={allocation.bookingNo}>
        <Link className="button button--quiet" to="/bookings">부킹 목록</Link>
      </PageHeader>
      <section className="panel" aria-label="부킹 정보">
        <dl className="facts order-facts">
          <div><dt>부킹 상태</dt><dd><StatusBadge status={allocation.bookingStatus} /></dd></div>
          <div>
            <dt>연결된 선적</dt>
            <dd>
              {allocation.shipment?.shipmentNo ?? '선적 대기'}
              {allocation.shipment && <div className="meta">{STATUS_LABELS[allocation.shipment.status as AnyStatus] ?? allocation.shipment.status}</div>}
            </dd>
          </div>
          <div>
            <dt>마지막 변경</dt>
            <dd>{allocation.updatedByRole && allocation.updatedAt
              ? <>{allocation.updatedByRole === 'OPERATOR' ? '운영자' : '화주'}<div className="meta">{formatDateTime(allocation.updatedAt)}</div></>
              : '변경 기록 없음'}</dd>
          </div>
        </dl>
      </section>

      <ErrorNote error={lockedError} />
      {allocation.editable
        ? <AllocationCandidates allocation={allocation} onSave={setAllocation} onLocked={showLockedAllocation}
          locked={lockedError !== null} />
        : <LockedAllocations allocation={allocation} />}
    </>
  )
}

interface AllocationActions {
  allocation: BookingAllocations
  onSave: (data: BookingAllocations) => void
  onLocked: (error: ApiError) => Promise<void>
}

function AllocationCandidates({ allocation, onSave, onLocked, locked }: AllocationActions & { locked: boolean }) {
  const { data: booking, error: bookingError } = useApi<Booking>(`/api/bookings/${allocation.bookingId}`)
  const { data: orders, error: orderError, refreshing, reload } = useApi<PurchaseOrder[]>('/api/purchase-orders?status=CARGO_READY')
  if (bookingError || orderError) return <ErrorNote error={bookingError ?? orderError} />
  if (!booking || !orders) return <p className="empty" role="status">배정할 품목을 불러오는 중입니다.</p>
  return <AllocationEditor allocation={allocation} orders={orders.filter((order) => order.shipperId === booking.shipperId)}
    onSave={onSave} onLocked={onLocked} onQuantityConflict={reload} blocked={locked || refreshing} />
}

function allocationDraft(allocation: BookingAllocations): Record<number, string> {
  return Object.fromEntries(allocation.lines.map(({ poLineId, quantity }) => [poLineId, String(quantity)]))
}

function AllocationEditor({ allocation, orders, onSave, onLocked, onQuantityConflict, blocked }: AllocationActions & {
  orders: PurchaseOrder[]
  onQuantityConflict: () => void
  blocked: boolean
}) {
  const [draft, setDraft] = useState(() => allocationDraft(allocation))
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<ApiError | null>(null)
  const [notice, setNotice] = useState('')
  const rows = orders.flatMap((order) => order.lines.map((line) => {
    const previous = line.allocations.find(({ bookingId }) => bookingId === allocation.bookingId)?.quantity ?? 0
    const limit = line.remainingQuantity + previous
    const value = draft[line.id] ?? ''
    const quantity = Number(value)
    const invalid = value !== '' && (!/^\d+$/.test(value) || quantity > limit)
    return { order, line, limit, value, quantity, invalid }
  }))
  const lines = rows.filter(({ quantity }) => quantity > 0).map(({ line, quantity }) => ({ poLineId: line.id, quantity }))
  const invalidQuantity = rows.some(({ invalid }) => invalid)
  const tooManyLines = lines.length > 200
  const candidateIds = new Set(rows.map(({ line }) => line.id))
  const missingLines = allocation.lines.some(({ poLineId }) => !candidateIds.has(poLineId))
  const cannotSave = busy || blocked || invalidQuantity || tooManyLines || missingLines

  async function save(event: FormEvent) {
    event.preventDefault()
    if (cannotSave) return
    setBusy(true)
    setError(null)
    setNotice('')
    const body: AllocationRequest = { lines }
    try {
      const next = await api<BookingAllocations>(`/api/bookings/${allocation.bookingId}/allocations`, { method: 'PUT', body })
      onSave(next)
      setDraft(allocationDraft(next))
      setNotice(next.lines.length ? '품목 배정을 저장했습니다.' : '품목 배정을 모두 해제했습니다.')
    } catch (e) {
      const error = e as ApiError
      if (error.code === 'ALLOCATION_LOCKED') {
        await onLocked(error)
      } else {
        setError(error)
        if (error.code === 'ALLOCATION_EXCEEDS_ORDER') onQuantityConflict()
      }
    } finally {
      setBusy(false)
    }
  }

  if (!rows.length && !missingLines) return <p className="empty">이 화주의 출고 확정 품목이 없습니다.</p>

  return (
    <form className="panel" onSubmit={save}>
      <h2>출고 확정 품목</h2>
      <p className="meta allocation-help">배정 가능 수량에는 이 부킹의 기존 배정이 포함됩니다. 0을 입력하거나 비워 두면 배정이 해제됩니다.</p>
      {notice && <p className="notice" role="status">{notice}</p>}
      <ErrorNote error={error} />
      {tooManyLines && <p className="error-note" role="alert">한 부킹에는 최대 200개 품목을 배정할 수 있습니다.</p>}
      {missingLines && <p className="error-note" role="alert">현재 배정과 출고 확정 목록이 일치하지 않습니다. 화면을 새로고침하세요.</p>}
      <div className="table-scroll">
        <table className="table" aria-label="출고 확정 품목">
          <thead>
            <tr><th scope="col">발주</th><th scope="col">품목</th><th scope="col" className="num">배정 가능 수량</th><th scope="col" className="num">이 부킹의 수량</th></tr>
          </thead>
          <tbody>
            {rows.map(({ order, line, limit, value, invalid }) => (
              <tr key={line.id}>
                <td><Link to={`/orders/${order.id}`}>{order.poNumber}</Link><div className="meta">{order.supplierName}</div></td>
                <td><strong>{line.description}</strong><div className="meta">{line.sku}</div></td>
                <td className="num">{limit.toLocaleString('ko-KR')}개</td>
                <td className="num">
                  <input className="allocation-quantity" type="text" inputMode="numeric" value={value} placeholder="0"
                    aria-label={`${order.poNumber} ${line.lineNo}번 품목 ${line.sku} 배정 수량`}
                    aria-invalid={invalid || undefined} aria-describedby={invalid ? `quantity-error-${line.id}` : undefined}
                    disabled={busy || blocked} onChange={(e) => {
                      const next = e.target.value
                      setDraft((current) => ({ ...current, [line.id]: next }))
                      setNotice('')
                    }} />
                  {invalid && <div className="allocation-error" id={`quantity-error-${line.id}`}>0~{limit.toLocaleString('ko-KR')} 사이의 정수를 입력하세요.</div>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className="actions">
        <button className="button button--primary" disabled={cannotSave}>
          {busy ? '저장 중' : '배정 저장'}
        </button>
      </div>
    </form>
  )
}

function LockedAllocations({ allocation }: { allocation: BookingAllocations }) {
  return (
    <section className="panel">
      <h2>배정된 품목</h2>
      <p className="meta allocation-help">이 부킹의 배정은 조회만 할 수 있습니다.</p>
      {allocation.lines.length === 0 ? <p className="meta">배정된 품목이 없습니다.</p> : (
        <div className="table-scroll">
          <table className="table" aria-label="배정된 품목">
            <thead><tr><th scope="col">발주</th><th scope="col">품목</th><th scope="col" className="num">배정 수량</th></tr></thead>
            <tbody>
              {allocation.lines.map((line) => (
                <tr key={line.poLineId}>
                  <td><Link to={`/orders/${line.poId}`}>{line.poNumber}</Link><div className="meta">{line.supplierName}</div></td>
                  <td><strong>{line.description}</strong><div className="meta">{line.sku}</div></td>
                  <td className="num">{line.quantity.toLocaleString('ko-KR')}개</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
