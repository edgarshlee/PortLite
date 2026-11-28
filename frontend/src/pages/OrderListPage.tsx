import { Link, useSearchParams } from 'react-router'
import { useAuth } from '../auth'
import { ErrorNote, Icon, Loading, StatusBadge } from '../components'
import { formatDateTime, STATUS_LABELS } from '../format'
import { useApi } from '../hooks'
import type { PurchaseOrder, PurchaseOrderStatus } from '../orders'

const STATUSES: PurchaseOrderStatus[] = ['OPEN', 'CARGO_READY', 'CANCELLED']
const count = (n: number) => n.toLocaleString('ko-KR')

/** 발주 목록 | 선택한 발주 상세. 선택은 ?po=<id>로 URL에 남는다. */
export function OrderListPage() {
  const { user } = useAuth()
  const isShipper = user?.role === 'SHIPPER'
  const [params, setParams] = useSearchParams()
  const status = STATUSES.find((value) => value === params.get('status'))
  const { data: orders, error, loading } = useApi<PurchaseOrder[]>(
    `/api/purchase-orders${status ? `?status=${status}` : ''}`,
  )
  const selected = orders?.find((order) => String(order.id) === params.get('po')) ?? orders?.[0]
  const selectSearch = (id: number) => {
    const next = new URLSearchParams(params)
    next.set('po', String(id))
    return `?${next}`
  }

  return (
    <div className="split split--orders">
      <section className="pane" aria-labelledby="orders-title">
        <header className="page-header">
          <h1 id="orders-title">{isShipper ? '내 발주' : '전체 발주'}</h1>
          {isShipper && <Link className="button button--primary" to="/orders/new"><Icon name="plus" small />발주 등록</Link>}
        </header>
        <nav className="filters" aria-label="상태별 보기">
          {[undefined, ...STATUSES].map((value) => (
            <button type="button" key={value ?? 'ALL'} aria-pressed={status === value}
              onClick={() => setParams(value ? { status: value } : {})}>
              {value ? STATUS_LABELS[value] : '전체'}
            </button>
          ))}
        </nav>

        <ErrorNote error={error} />
        {loading && <Loading label="발주를 불러오는 중입니다." rows={5} />}
        {orders?.length === 0 && (
          <p className="empty">
            {status ? `${STATUS_LABELS[status]} 상태인 발주가 없습니다. 다른 상태를 보려면 필터를 바꾸세요.` : '등록된 발주가 없습니다.'}
          </p>
        )}
        {orders && orders.length > 0 && (
          <div className="table-scroll">
            <table className="table table--orders" aria-label="발주 목록">
              <thead>
                <tr>
                  <th scope="col">PO · 공급사</th>
                  <th scope="col">상태</th>
                  <th scope="col" className="hide-sm">출고 가능일</th>
                  <th scope="col" className="hide-sm">배정 진행</th>
                  <th scope="col" className="num">잔량</th>
                </tr>
              </thead>
              <tbody>
                {orders.map((order) => {
                  const total = order.lines.reduce((sum, line) => sum + line.quantity, 0)
                  const allocated = order.lines.reduce((sum, line) => sum + line.allocatedQuantity, 0)
                  const isSelected = order.id === selected?.id
                  return (
                    <tr key={order.id} aria-selected={isSelected}>
                      <td>
                        <Link className="row-link" to={selectSearch(order.id)} aria-current={isSelected ? 'true' : undefined}>
                          {order.poNumber}
                        </Link>
                        <div className="meta">
                          {order.supplierName}
                          {!isShipper && <> · 화주 #{order.shipperId}</>}
                        </div>
                      </td>
                      <td><StatusBadge status={order.status} /></td>
                      <td className="hide-sm">{order.cargoReadyDate ?? <span className="caption">미정</span>}</td>
                      <td className="hide-sm">
                        {order.status === 'CANCELLED' ? <span className="caption">—</span> : (
                          <div className="progress">
                            <span className="bar"><b style={{ width: `${total ? (allocated / total) * 100 : 0}%` }} /></span>
                            <span className="caption">{count(allocated)} / {count(total)}</span>
                          </div>
                        )}
                      </td>
                      <td className="num"><strong>{count(total - allocated)}</strong></td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <aside className="pane" aria-labelledby="po-title">
        {selected ? <OrderSummary order={selected} showShipper={!isShipper} /> : !loading && (
          <p className="empty">발주를 고르면 품목과 배정 현황이 여기에 보입니다.</p>
        )}
      </aside>
    </div>
  )
}

function OrderSummary({ order, showShipper }: { order: PurchaseOrder; showShipper: boolean }) {
  const total = order.lines.reduce((sum, line) => sum + line.quantity, 0)
  const remaining = order.lines.reduce((sum, line) => sum + line.remainingQuantity, 0)
  return (
    <>
      <div className="pane-head">
        <div>
          <h2 id="po-title" className="code">{order.poNumber}</h2>
          <p className="meta">{order.supplierName}</p>
        </div>
      </div>
      <dl className="facts order-facts">
        <div><dt>상태</dt><dd><StatusBadge status={order.status} /></dd></div>
        <div><dt>출고 가능일</dt><dd>{order.cargoReadyDate ?? '미확정'}</dd></div>
        <div><dt>등록 시각</dt><dd>{formatDateTime(order.createdAt)}</dd></div>
        {showShipper && <div><dt>화주</dt><dd>#{order.shipperId}</dd></div>}
      </dl>
      <div className="section-title">
        <h3>품목 {order.lines.length}개</h3>
        <span className="caption">발주 {count(total)} · 잔량 {count(remaining)}</span>
      </div>
      {order.lines.map((line) => (
        <div className="line-item" key={line.id}>
          <strong>{line.description}</strong>
          <div className="qtys">
            <span className="bar"><b style={{ width: `${line.quantity ? (line.allocatedQuantity / line.quantity) * 100 : 0}%` }} /></span>
            <span className="num"><strong>{count(line.allocatedQuantity)}</strong> <span className="caption">/ {count(line.quantity)}</span></span>
          </div>
          <div className="alloc">
            <span>{line.sku}</span>
            {line.allocations.length === 0
              ? <span>배정한 부킹 없음</span>
              : line.allocations.map((a) => (
                <Link key={a.bookingId} to={`/bookings/${a.bookingId}/allocations`}>{a.bookingNo} · {count(a.quantity)}</Link>
              ))}
          </div>
        </div>
      ))}
      <div className="side-actions">
        <Link className="button button--primary" to={`/orders/${order.id}`}>발주 상세</Link>
      </div>
    </>
  )
}
