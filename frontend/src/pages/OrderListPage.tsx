import { Link, useSearchParams } from 'react-router'
import { useAuth } from '../auth'
import { ErrorNote, PageHeader, StatusBadge } from '../components'
import { STATUS_LABELS } from '../format'
import { useApi } from '../hooks'
import { orderApi } from '../orderMock'
import type { PurchaseOrder, PurchaseOrderStatus } from '../orders'

const STATUSES: PurchaseOrderStatus[] = ['OPEN', 'CARGO_READY', 'CANCELLED']

export function OrderListPage() {
  const { user } = useAuth()
  const isShipper = user?.role === 'SHIPPER'
  const [params, setParams] = useSearchParams()
  const status = STATUSES.find((value) => value === params.get('status'))
  const { data: orders, error, loading } = useApi<PurchaseOrder[]>(
    `/api/purchase-orders${status ? `?status=${status}` : ''}`, orderApi,
  )

  return (
    <>
      <PageHeader title={isShipper ? '내 발주' : '전체 발주'}
        description="시연용 발주 데이터입니다. 변경 내용은 이 브라우저에 저장됩니다.">
        {isShipper && <Link className="button button--primary" to="/orders/new">발주 등록</Link>}
      </PageHeader>
      <nav className="filters" aria-label="상태별 보기">
        {[undefined, ...STATUSES].map((value) => (
          <button type="button" key={value ?? 'ALL'} aria-pressed={status === value}
            onClick={() => setParams(value ? { status: value } : {})}>
            {value ? STATUS_LABELS[value] : '전체'}
          </button>
        ))}
      </nav>

      <ErrorNote error={error} />
      {loading && <p className="empty" role="status">발주를 불러오는 중입니다.</p>}
      {orders?.length === 0 && <p className="empty">해당하는 발주가 없습니다.</p>}
      {orders?.map((order) => (
        <section className="panel" key={order.id} aria-labelledby={`order-${order.id}`}>
          <div className="panel-head">
            <div>
              <h2 id={`order-${order.id}`} className="order-heading">
                <Link className="order-number" to={`/orders/${order.id}`}>{order.poNumber}</Link>
              </h2>
              <p className="meta">
                {order.supplierName}
                {!isShipper && <> · 화주 #{order.shipperId}</>}
              </p>
            </div>
            <div className="list-meta">
              <StatusBadge status={order.status} />
              {order.cargoReadyDate && <span className="meta">출고 가능일 {order.cargoReadyDate}</span>}
            </div>
          </div>
          <div className="table-scroll">
            <table className="table" aria-labelledby={`order-${order.id}`}>
              <thead>
                <tr>
                  <th scope="col">품목</th>
                  <th scope="col" className="num">발주 수량</th>
                  <th scope="col" className="num">배정 수량</th>
                  <th scope="col" className="num">잔량</th>
                </tr>
              </thead>
              <tbody>
                {order.lines.map((line) => (
                  <tr key={line.id}>
                    <td><strong>{line.description}</strong><div className="meta">{line.sku}</div></td>
                    <td className="num">{line.quantity.toLocaleString('ko-KR')}</td>
                    <td className="num">{line.allocatedQuantity.toLocaleString('ko-KR')}</td>
                    <td className="num"><strong>{line.remainingQuantity.toLocaleString('ko-KR')}</strong></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      ))}
    </>
  )
}
