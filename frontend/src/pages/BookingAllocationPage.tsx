import { useRef, useState, type FormEvent } from 'react'
import { allocationRows, currentAllocation, withLatestStatus } from '../allocation'
import { Link, useParams } from 'react-router'
import { api, type ApiError, type Booking, type Shipment } from '../api'
import { CutoffBox, DelayBadge, ErrorNote, Icon, Lane, Loading, Milestones, StatusBadge } from '../components'
import { formatDateTime, modeLabel, STATUS_LABELS, type AnyStatus } from '../format'
import { useApi } from '../hooks'
import { isDelayed, milestoneOf, rescheduledFrom, shortDate } from '../milestoneView'
import type { Milestone } from '../milestones'
import type { AllocationRequest, BookingAllocations, PurchaseOrder } from '../orders'

const count = (n: number) => n.toLocaleString('ko-KR')

/** 부킹 목록 | 품목 배정 | 운송. 1280px 이하에서는 운송 열이 배정 위 띠로 접힌다(styles.css). */
export function BookingAllocationPage() {
  const { id } = useParams()
  const bookings = useApi<Booking[]>('/api/bookings')
  const { data, error, loading } = useApi<BookingAllocations>(`/api/bookings/${id}/allocations`)
  // 저장·잠금으로 바뀐 최신 배정 응답. 카드·운송 열·편집기가 같은 상태를 쓰도록 여기서 들고 있는다
  const [latest, setLatest] = useState<{ base: BookingAllocations; value: BookingAllocations } | null>(null)
  const current = currentAllocation(data, latest)
  const list = bookings.data && current ? withLatestStatus(bookings.data, current) : bookings.data
  const booking = list?.find((b) => String(b.id) === id)
  const shipments = useApi<Shipment[]>('/api/shipments')
  const delayed = new Set(shipments.data?.filter(isDelayed).map((s) => s.bookingId))

  return (
    <div className="split split--allocation">
      <section className="pane pane--list" aria-labelledby="bookings-title">
        <header className="page-header"><h1 id="bookings-title">부킹</h1></header>
        <ErrorNote error={bookings.error} />
        {bookings.loading && <Loading label="부킹을 불러오는 중입니다." />}
        <ul className="cards">
          {list?.map((b) => (
            <li key={b.id}>
              <Link className="card" to={`/bookings/${b.id}/allocations`} aria-current={String(b.id) === id ? 'page' : undefined}>
                <div className="card-top">
                  <Icon name="box" />
                  <span className="card-title code">{b.bookingNo}</span>
                  <StatusBadge status={b.status} />
                </div>
                <Lane pol={b.pol} pod={b.pod} />
                <div className="card-foot">
                  <span>{b.shipment?.shipmentNo ?? '선적 없음'}{delayed.has(b.id) && <span className="late-mark"> · 지연</span>}</span>
                  <span>ETD {b.etd}</span>
                </div>
              </Link>
            </li>
          ))}
        </ul>
      </section>

      {data ? <BookingAllocation key={data.bookingId} initial={data} booking={booking} onChange={(value) => setLatest({ base: data, value })} onLocked={bookings.reload} /> : (
        <section className="pane pane--detail" aria-label="품목 배정">
          {loading && <Loading label="품목 배정을 불러오는 중입니다." />}
          <ErrorNote error={error} />
          {error && <Link className="button" to="/bookings">부킹 목록</Link>}
        </section>
      )}
    </div>
  )
}

function BookingAllocation({ initial, booking, onChange, onLocked }: {
  initial: BookingAllocations
  booking?: Booking
  onChange: (allocation: BookingAllocations) => void
  onLocked: () => void
}) {
  const [allocation, setAllocationState] = useState(initial)
  const setAllocation = (next: BookingAllocations) => {
    setAllocationState(next)
    onChange(next)
  }
  const [lockedError, setLockedError] = useState<ApiError | null>(null)

  async function showLockedAllocation(error: ApiError) {
    setLockedError(error)
    onLocked() // 거절 사유 등 목록 정보도 다시 받는다
    try {
      setAllocation(await api<BookingAllocations>(`/api/bookings/${allocation.bookingId}/allocations`))
    } catch {
      // 최신 상태를 조회하지 못해도 서버가 알려준 편집 잠금 사유를 유지한다.
    }
  }

  return (
    <>
      <section className="pane pane--detail" aria-labelledby="allocation-title">
        <div className="pane-head">
          <div>
            <h2 id="allocation-title" className="code">{allocation.bookingNo}</h2>
            <p className="meta">
              품목 배정 · {allocation.updatedByRole && allocation.updatedAt
                ? <>마지막 변경 {allocation.updatedByRole === 'OPERATOR' ? '운영자' : '화주'} {formatDateTime(allocation.updatedAt)}</>
                : '변경 기록 없음'}
            </p>
          </div>
          <Link className="button button--small" to="/bookings">부킹 목록</Link>
        </div>
        <ErrorNote error={lockedError} />
        {allocation.editable
          ? <AllocationCandidates allocation={allocation} onSave={setAllocation} onLocked={showLockedAllocation}
            locked={lockedError !== null} />
          : <LockedAllocations allocation={allocation} />}
      </section>
      {booking && <Voyage booking={booking} allocation={allocation} />}
    </>
  )
}

/** 운송 열: 백엔드에 있는 값(항로, 방식, ETD, 선적 ETA·진행, 배정 합계)만 보여준다. */
function Voyage({ booking, allocation }: { booking: Booking; allocation: BookingAllocations }) {
  const total = allocation.lines.reduce((sum, line) => sum + line.quantity, 0)
  return (
    <aside className="pane pane--context voyage" aria-labelledby="voyage-title">
      <div className="voyage-title">
        <h3 id="voyage-title">운송</h3>
        <StatusBadge status={(allocation.shipment?.status as AnyStatus | undefined) ?? booking.status} />
      </div>
      <Lane pol={booking.pol} pod={booking.pod} size="large" />
      {booking.shipment ? <ShipmentFacts booking={booking} shipmentId={booking.shipment.id} total={total} lines={allocation.lines.length} /> : (
        <>
          <dl className="kv">
            <dt>방식</dt><dd>{modeLabel(booking.mode)}</dd>
            <dt>출항 예정 (ETD)</dt><dd>{booking.etd}</dd>
            <dt>배정</dt><dd>품목 {allocation.lines.length}개 · {count(total)}개</dd>
          </dl>
          <p className="meta">
            {booking.status === 'REJECTED'
              ? `거절됨: ${booking.rejectReason ?? '사유 없음'}`
              : '운영자가 부킹을 승인하면 선적이 예약되고 진행 상황이 여기에 보입니다.'}
          </p>
        </>
      )}
    </aside>
  )
}

function ShipmentFacts({ booking, shipmentId, total, lines }: { booking: Booking; shipmentId: number; total: number; lines: number }) {
  const { data: shipment, error } = useApi<Shipment>(`/api/shipments/${shipmentId}`)
  const departure = shipment && milestoneOf(shipment, 'DEPARTURE')
  const arrival = shipment && milestoneOf(shipment, 'ARRIVAL')
  return (
    <>
      <dl className="kv">
        <dt>선적</dt><dd className="code">{booking.shipment?.shipmentNo}</dd>
        <dt>선사 참조</dt><dd>{booking.shipment?.carrierBookingRef}</dd>
        <dt>방식</dt><dd>{modeLabel(booking.mode)}</dd>
        <dt>출항 (ETD)</dt><dd>{departure ? <PlanActual m={departure} /> : booking.etd}</dd>
        {arrival && <><dt>도착 (ETA)</dt><dd><PlanActual m={arrival} /></dd></>}
        <dt>배정</dt><dd>품목 {lines}개 · {count(total)}개</dd>
      </dl>
      <ErrorNote error={error} />
      {shipment && shipment.status !== 'CANCELLED' && <CutoffBox shipment={shipment} />}
      {shipment && (
        <section className="card-panel" aria-labelledby="progress-title">
          <div className="section-title section-title--tight">
            <h3 id="progress-title">마일스톤 {isDelayed(shipment) && <DelayBadge />}</h3>
            <Link className="caption" to={`/shipments/${shipment.id}`}>상세·이력</Link>
          </div>
          <Milestones shipment={shipment} vertical />
        </section>
      )}
    </>
  )
}

/** "12-11 (예정 12-10)" 또는 "12-27 예정 (최초 12-24)" */
function PlanActual({ m }: { m: Milestone }) {
  if (m.actualAt) return <>{shortDate(m.actualAt)} 실제{m.plannedAt && <span className="meta"> · 예정 {shortDate(m.plannedAt)}</span>}</>
  if (!m.plannedAt) return <>예정 없음</>
  const from = rescheduledFrom(m)
  return <>{shortDate(m.plannedAt)} 예정{from && <span className="meta"> · 최초 {from}</span>}</>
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
  if (!booking || !orders) return <Loading label="배정할 품목을 불러오는 중입니다." />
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
  const formRef = useRef<HTMLFormElement>(null)
  const rows = allocationRows(orders, allocation, draft)
  const lines = rows.filter(({ quantity }) => quantity > 0).map(({ line, quantity }) => ({ poLineId: line.id, quantity }))
  const invalidRows = rows.filter(({ invalid }) => invalid)
  const tooManyLines = lines.length > 200
  const candidateIds = new Set(rows.map(({ line }) => line.id))
  const missingLines = allocation.lines.some(({ poLineId }) => !candidateIds.has(poLineId))
  const cannotSave = busy || blocked || invalidRows.length > 0 || tooManyLines || missingLines
  const savedTotal = allocation.lines.reduce((sum, line) => sum + line.quantity, 0)
  const draftTotal = rows.reduce((sum, { invalid, quantity }) => sum + (invalid ? 0 : quantity || 0), 0)
  const dirty = rows.some(({ changed }) => changed)

  async function save(event: FormEvent) {
    event.preventDefault()
    if (invalidRows.length) {
      formRef.current?.querySelector<HTMLInputElement>('[aria-invalid="true"]')?.focus()
      return
    }
    if (cannotSave || !dirty) return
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

  if (!rows.length && !missingLines) return <p className="empty">이 화주의 출고 확정 품목이 없습니다. 공급사가 출고를 확정하면 여기에서 배정할 수 있습니다.</p>

  return (
    <form ref={formRef} onSubmit={save} noValidate>
      <p className="meta allocation-help">출고 확정된 품목만 보입니다. 배정 가능 수량에는 이 부킹의 기존 배정이 포함되고, 0을 넣거나 비워 두면 배정이 해제됩니다.</p>
      {notice && <p className="notice" role="status">{notice}</p>}
      <ErrorNote error={error} />
      {tooManyLines && <p className="error-note" role="alert">한 부킹에는 최대 200개 품목을 배정할 수 있습니다.</p>}
      {missingLines && <p className="error-note" role="alert">현재 배정과 출고 확정 목록이 일치하지 않습니다. 화면을 새로고침하세요.</p>}
      <div className="table-scroll">
        <table className="table table--fit" aria-label="출고 확정 품목">
          <thead>
            <tr><th scope="col">품목 · 발주</th><th scope="col" className="num">배정 가능</th><th scope="col" className="num qty-cell">이 부킹 배정</th></tr>
          </thead>
          <tbody>
            {rows.map(({ order, line, others, limit, value, invalid, message, changed }) => (
              <tr key={line.id}>
                <td>
                  <strong>{line.description}</strong>
                  <div className="meta"><Link to={`/orders/${order.id}`}>{order.poNumber}</Link> · {line.sku}</div>
                </td>
                <td className="num">
                  <strong>{count(limit)}</strong>
                  <div className="caption">발주 {count(line.quantity)} · 다른 부킹 {count(others)}</div>
                </td>
                <td className="num qty-cell">
                  <input className={`allocation-quantity${changed ? ' changed' : ''}`}
                    type="text" inputMode="numeric" autoComplete="off" name={`qty-${line.id}`} value={value} placeholder="0"
                    aria-label={`${order.poNumber} ${line.lineNo}번 품목 ${line.sku} 배정 수량, 최대 ${limit}`}
                    aria-invalid={invalid || undefined} aria-describedby={invalid ? `quantity-error-${line.id}` : undefined}
                    disabled={busy || blocked} onChange={(e) => {
                      const next = e.target.value
                      setDraft((current) => ({ ...current, [line.id]: next }))
                      setNotice('')
                    }} />
                  {invalid && <div className="allocation-error" id={`quantity-error-${line.id}`}><Icon name="alert" small />{message}</div>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className={`savebar${invalidRows.length ? ' savebar--error' : dirty ? '' : ' savebar--clean'}`}>
        <p className="savebar-summary" id="save-summary" aria-live="polite">
          {invalidRows.length
            ? <>저장된 배정 <b>{count(savedTotal)}</b> · <span className="savebar-why">{invalidRows.map(({ line }) => line.description).join(', ')} 수량을 고치면 저장할 수 있습니다.</span></>
            : dirty
              ? <>저장된 배정 <b>{count(savedTotal)}</b> → 변경 후 <b>{count(draftTotal)}</b> ({draftTotal - savedTotal >= 0 ? '+' : ''}{count(draftTotal - savedTotal)})</>
              : <>변경 사항 없음 · 저장된 배정 <b>{count(savedTotal)}</b></>}
        </p>
        <div className="actions">
          <button type="button" className="button" disabled={busy || !dirty} onClick={() => setDraft(allocationDraft(allocation))}>되돌리기</button>
          <button className="button button--primary" aria-disabled={cannotSave || !dirty} aria-busy={busy || undefined}
            aria-describedby="save-summary">
            {busy ? <><span className="spinner" aria-hidden="true" />저장 중…</> : '배정 저장'}
          </button>
        </div>
      </div>
    </form>
  )
}

function LockedAllocations({ allocation }: { allocation: BookingAllocations }) {
  return (
    <>
      <p className="meta allocation-help">이 부킹의 배정은 조회만 할 수 있습니다{allocation.shipment ? ` (선적 ${STATUS_LABELS[allocation.shipment.status as AnyStatus] ?? allocation.shipment.status})` : ''}.</p>
      {allocation.lines.length === 0 ? <p className="empty">배정된 품목이 없습니다.</p> : (
        <div className="table-scroll">
          <table className="table table--fit" aria-label="배정된 품목">
            <thead><tr><th scope="col">품목 · 발주</th><th scope="col" className="num">배정 수량</th></tr></thead>
            <tbody>
              {allocation.lines.map((line) => (
                <tr key={line.poLineId}>
                  <td>
                    <strong>{line.description}</strong>
                    <div className="meta"><Link to={`/orders/${line.poId}`}>{line.poNumber}</Link> · {line.sku} · {line.supplierName}</div>
                  </td>
                  <td className="num">{count(line.quantity)}개</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  )
}
