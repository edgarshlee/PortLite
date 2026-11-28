import type { Shipment } from '../api'
import { useAuth } from '../auth'
import { ErrorNote, Lane, Loading, Milestones, PageHeader } from '../components'
import { useApi } from '../hooks'

export function ShipmentListPage() {
  const { user } = useAuth()
  const { data: shipments, error, loading } = useApi<Shipment[]>('/api/shipments')
  const isOperator = user?.role === 'OPERATOR'

  return (
    <>
      <PageHeader title={isOperator ? '전체 선적' : '선적'} description="운영자가 부킹을 승인하면 선적이 예약되고, 출항과 도착이 이 진행선에 표시됩니다." />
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
                <th scope="col">출항 예정</th>
                <th scope="col">도착 예정</th>
              </tr>
            </thead>
            <tbody>
              {shipments.map((shipment) => (
                <tr key={shipment.id}>
                  <td>
                    <span className="strong">{shipment.shipmentNo}</span>
                    <div className="meta">선사 참조 {shipment.carrierBookingRef}</div>
                  </td>
                  <td>
                    <Lane pol={shipment.pol} pod={shipment.pod} />
                  </td>
                  <td>
                    <Milestones status={shipment.status} delayed={shipment.delayed} />
                  </td>
                  <td>{shipment.plannedEtd}</td>
                  <td>
                    {shipment.latestEta.slice(0, 10)}
                    {shipment.latestEta !== shipment.originalEta && <div className="meta">최초 {shipment.originalEta.slice(0, 10)}</div>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  )
}
