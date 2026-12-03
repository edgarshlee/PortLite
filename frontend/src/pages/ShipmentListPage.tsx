import { Link } from 'react-router'
import type { Shipment } from '../api'
import { useAuth } from '../auth'
import { ErrorNote, Lane, Loading, Milestones, PageHeader } from '../components'
import { useApi } from '../hooks'
import { milestoneOf, rescheduledFrom, shortDate } from '../milestoneView'
import type { MilestoneCode } from '../milestones'

export function ShipmentListPage() {
  const { user } = useAuth()
  const { data: shipments, error, loading } = useApi<Shipment[]>('/api/shipments')
  const isOperator = user?.role === 'OPERATOR'

  return (
    <>
      <PageHeader title={isOperator ? '전체 선적' : '선적'} description="부킹 승인부터 인도까지 6단계를 예정과 실제로 추적합니다. 예정일이 하루 넘게 지났거나 도착이 밀리면 지연으로 표시됩니다." />
      <ErrorNote error={error} />
      {loading && <Loading label="선적을 불러오는 중입니다." />}
      {shipments?.length === 0 && <p className="empty">아직 예약된 선적이 없습니다. 부킹이 승인되면 여기에 나타납니다.</p>}
      {shipments && shipments.length > 0 && (
        <div className="panel table-scroll">
          <table className="table">
            <thead>
              <tr>
                <th scope="col">선적</th>
                <th scope="col">항로</th>
                <th scope="col">진행</th>
                <th scope="col">출항 (ETD)</th>
                <th scope="col">도착 (ETA)</th>
              </tr>
            </thead>
            <tbody>
              {shipments.map((shipment) => (
                <tr key={shipment.id}>
                  <td>
                    <Link className="strong" to={`/shipments/${shipment.id}`}>{shipment.shipmentNo}</Link>
                    <div className="meta">선사 참조 {shipment.carrierBookingRef}</div>
                  </td>
                  <td>
                    <Lane pol={shipment.pol} pod={shipment.pod} />
                  </td>
                  <td>
                    <Milestones shipment={shipment} />
                  </td>
                  <td className="num"><PlanVsActual shipment={shipment} code="DEPARTURE" /></td>
                  <td className="num"><PlanVsActual shipment={shipment} code="ARRIVAL" /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  )
}

/** 실제가 있으면 "실제 MM-DD", 없으면 예정. 예정이 바뀌었으면 아래에 "최초 MM-DD". */
function PlanVsActual({ shipment, code }: { shipment: Shipment; code: MilestoneCode }) {
  const m = milestoneOf(shipment, code)
  if (!m?.plannedAt && !m?.actualAt) return <span className="meta">예정 없음</span>
  const from = rescheduledFrom(m)
  return (
    <>
      {m.actualAt ? <>실제 {shortDate(m.actualAt)}{m.late && <span className="late-mark"> · 늦음</span>}</> : <>예정 {shortDate(m.plannedAt!)}</>}
      {m.actualAt && m.plannedAt && <div className="meta">예정 {shortDate(m.plannedAt)}</div>}
      {!m.actualAt && from && <div className="meta">최초 {from}</div>}
    </>
  )
}
