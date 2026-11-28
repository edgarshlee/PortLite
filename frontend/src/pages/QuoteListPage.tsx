import { Link } from 'react-router'
import type { Quote } from '../api'
import { useAuth } from '../auth'
import { ErrorNote, Lane, Loading, PageHeader, StatusBadge } from '../components'
import { cargoSummary, formatAmount, formatDateTime } from '../format'
import { useApi } from '../hooks'

export function QuoteListPage() {
  const { user } = useAuth()
  const { data: quotes, error, loading } = useApi<Quote[]>('/api/quotes')
  const isShipper = user?.role === 'SHIPPER'

  return (
    <>
      <PageHeader title={isShipper ? '내 견적' : '전체 견적'}>
        {isShipper && (
          <Link className="button button--primary" to="/quotes/new">
            견적 요청
          </Link>
        )}
      </PageHeader>
      <ErrorNote error={error} />
      {loading && <Loading label="견적을 불러오는 중입니다." />}
      {quotes?.length === 0 && (
        <p className="empty">
          아직 받은 견적이 없습니다. {isShipper && <Link to="/quotes/new">출발항과 도착항을 골라 첫 견적을 받아 보세요.</Link>}
        </p>
      )}
      {quotes && quotes.length > 0 && (
        <div className="panel table-scroll">
          <table className="table">
            <thead>
              <tr>
                <th scope="col">견적</th>
                <th scope="col">항로</th>
                <th scope="col">화물</th>
                <th scope="col">출항 예정</th>
                <th scope="col" className="num">
                  합계
                </th>
                <th scope="col">상태</th>
                <th scope="col">수락 기한</th>
              </tr>
            </thead>
            <tbody>
              {quotes.map((quote) => (
                <tr key={quote.id}>
                  <td>
                    <Link to={`/quotes/${quote.id}`}>#{quote.id}</Link>
                  </td>
                  <td>
                    <Lane pol={quote.pol} pod={quote.pod} />
                  </td>
                  <td>{cargoSummary(quote)}</td>
                  <td>{quote.etd}</td>
                  <td className="num">
                    {quote.totals.map((t) => (
                      <div key={t.currency}>
                        {t.currency} {formatAmount(t.amount)}
                      </div>
                    ))}
                  </td>
                  <td>
                    <StatusBadge status={quote.status} />
                  </td>
                  <td>{formatDateTime(quote.validUntil)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  )
}
