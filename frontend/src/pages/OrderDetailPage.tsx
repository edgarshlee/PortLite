import { useState, type FormEvent } from 'react'
import { Link, useLocation, useParams } from 'react-router'
import type { ApiError } from '../api'
import { useAuth } from '../auth'
import { ErrorNote, PageHeader, StatusBadge } from '../components'
import { formatDateTime, STATUS_LABELS, type AnyStatus } from '../format'
import { useApi } from '../hooks'
import { orderApi } from '../orderMock'
import type { CargoReadyRequest, PoLine, PurchaseOrder } from '../orders'

export function OrderDetailPage() {
  const { id } = useParams()
  const { data, error, loading } = useApi<PurchaseOrder>(`/api/purchase-orders/${id}`, orderApi)
  const notice = (useLocation().state as { notice?: string } | null)?.notice
  if (data) return <OrderDetail key={data.id} initial={data} initialNotice={notice} />
  return (
    <>
      <PageHeader title="발주 상세"><Link className="button button--quiet" to="/orders">발주 목록</Link></PageHeader>
      {loading && <p className="empty" role="status">발주를 불러오는 중입니다.</p>}
      <ErrorNote error={error} />
    </>
  )
}

function OrderDetail({ initial, initialNotice }: { initial: PurchaseOrder; initialNotice?: string }) {
  const { user } = useAuth()
  const [order, setOrder] = useState(initial)
  const [notice, setNotice] = useState(initialNotice)
  const [error, setError] = useState<ApiError | null>(null)
  const [busy, setBusy] = useState(false)
  const [confirmCancel, setConfirmCancel] = useState(false)
  const canChange = user?.role === 'SHIPPER' && order.status !== 'CANCELLED'

  async function change(action: 'cargo-ready' | 'cancel', body?: CargoReadyRequest) {
    if (busy) return
    setBusy(true)
    setError(null)
    setNotice(undefined)
    try {
      const next = await orderApi<PurchaseOrder>(`/api/purchase-orders/${order.id}/${action}`, { method: 'POST', body })
      setOrder(next)
      setNotice(action === 'cancel' ? '발주를 취소했습니다.' : '출고 가능일을 저장했습니다.')
    } catch (e) {
      setError(e as ApiError)
    } finally {
      setConfirmCancel(false)
      setBusy(false)
    }
  }

  function saveDate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const cargoReadyDate = new FormData(event.currentTarget).get('cargoReadyDate')
    if (typeof cargoReadyDate === 'string') void change('cargo-ready', { cargoReadyDate })
  }

  return (
    <>
      <PageHeader title={order.poNumber} description={order.supplierName}>
        <Link className="button button--quiet" to="/orders">발주 목록</Link>
      </PageHeader>
      {notice && <p className="notice" role="status">{notice}</p>}
      <ErrorNote error={error} />
      <section className="panel" aria-label="발주 정보">
        <dl className="facts order-facts">
          <div><dt>발주 상태</dt><dd><StatusBadge status={order.status} /></dd></div>
          <div><dt>출고 가능일</dt><dd>{order.cargoReadyDate ?? '미확정'}</dd></div>
          <div><dt>등록 시각</dt><dd>{formatDateTime(order.createdAt)}</dd></div>
          {user?.role === 'OPERATOR' && <div><dt>화주</dt><dd>#{order.shipperId}</dd></div>}
        </dl>
        {canChange && (
          <div className="order-actions">
            <form className="row-actions" onSubmit={saveDate}>
              <label className="field"><span>출고 가능일 입력</span>
                <input type="date" name="cargoReadyDate" required defaultValue={order.cargoReadyDate ?? ''} />
              </label>
              <button className="button button--primary" disabled={busy}>
                {order.status === 'OPEN' ? '출고 확정' : '출고일 변경'}
              </button>
            </form>
            {confirmCancel ? (
              <div className="row-actions" role="group" aria-label="발주 취소 확인">
                <span>이 발주를 취소하시겠습니까?</span>
                <button type="button" className="button button--danger" disabled={busy} onClick={() => void change('cancel')}>취소 확정</button>
                <button type="button" className="button button--quiet" disabled={busy} onClick={() => setConfirmCancel(false)}>돌아가기</button>
              </div>
            ) : (
              <button type="button" className="button button--quiet" disabled={busy} onClick={() => setConfirmCancel(true)}>발주 취소</button>
            )}
          </div>
        )}
      </section>
      {order.lines.map((line) => <LineAllocations key={line.id} line={line} />)}
    </>
  )
}

function LineAllocations({ line }: { line: PoLine }) {
  const allocationLabel = line.allocatedQuantity === line.quantity ? '전량 배정' : line.allocatedQuantity > 0 ? '부분 배정' : '미배정'
  const heading = `line-${line.id}`
  return (
    <section className="panel" aria-labelledby={heading}>
      <div className="panel-head">
        <div><h2 id={heading} className="order-heading">{line.description}</h2><p className="meta">{line.sku}</p></div>
        <span className="meta">{allocationLabel}</span>
      </div>
      <dl className="facts order-line-facts">
        <div><dt>발주 수량</dt><dd>{line.quantity.toLocaleString('ko-KR')}개</dd></div>
        <div><dt>배정 수량</dt><dd>{line.allocatedQuantity.toLocaleString('ko-KR')}개</dd></div>
        <div><dt>잔량</dt><dd>{line.remainingQuantity.toLocaleString('ko-KR')}개</dd></div>
      </dl>
      {line.allocations.length === 0 ? <p className="meta">배정된 부킹이 없습니다.</p> : (
        <div className="table-scroll">
          <table className="table" aria-label={`${line.description} 배정 내역`}>
            <thead>
              <tr><th scope="col">부킹</th><th scope="col">부킹 상태</th><th scope="col">선적</th><th scope="col" className="num">배정 수량</th></tr>
            </thead>
            <tbody>
              {line.allocations.map(({ bookingId, bookingNo, bookingStatus, shipment, quantity }) => (
                <tr key={bookingId}>
                  <td><Link to={`/bookings/${bookingId}/allocations`}>{bookingNo}</Link></td>
                  <td><StatusBadge status={bookingStatus} /></td>
                  <td>{shipment ? <>{shipment.shipmentNo}<div className="meta">{STATUS_LABELS[shipment.status as AnyStatus] ?? shipment.status}</div></> : <span className="meta">선적 대기</span>}</td>
                  <td className="num">{quantity.toLocaleString('ko-KR')}개</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
