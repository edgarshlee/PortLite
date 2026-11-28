import { useRef, useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router'
import { ApiError } from '../api'
import { ErrorNote, PageHeader } from '../components'
import { orderApi } from '../orderMock'
import type { NewPurchaseOrder, PurchaseOrder } from '../orders'

type LineDraft = { id: number; sku: string; description: string; quantity: string }

function blankLine(id: number): LineDraft {
  return { id, sku: '', description: '', quantity: '1' }
}

export function OrderNewPage() {
  const navigate = useNavigate()
  const nextId = useRef(1)
  const [poNumber, setPoNumber] = useState('')
  const [supplierName, setSupplierName] = useState('')
  const [lines, setLines] = useState<LineDraft[]>([blankLine(0)])
  const [error, setError] = useState<ApiError | null>(null)
  const [busy, setBusy] = useState(false)

  function updateLine(id: number, key: 'sku' | 'description' | 'quantity', value: string) {
    setLines((current) => current.map((line) => line.id === id ? { ...line, [key]: value } : line))
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (busy) return
    const body: NewPurchaseOrder = {
      poNumber: poNumber.trim(), supplierName: supplierName.trim(),
      lines: lines.map(({ sku, description, quantity }) => ({ sku: sku.trim(), description: description.trim(), quantity: Number(quantity) })),
    }
    if (!body.poNumber || !body.supplierName || body.lines.some((line) => !line.sku || !line.description)) {
      setError(new ApiError(400, '발주번호, 공급사, SKU, 품목명을 입력하세요.'))
      return
    }

    setBusy(true)
    setError(null)
    try {
      const order = await orderApi<PurchaseOrder>('/api/purchase-orders', { method: 'POST', body })
      navigate(`/orders/${order.id}`, { replace: true, state: { notice: '발주를 등록했습니다.' } })
    } catch (e) {
      setError(e as ApiError)
      setBusy(false)
    }
  }

  return (
    <>
      <PageHeader title="발주 등록"><Link className="button button--quiet" to="/orders">발주 목록</Link></PageHeader>
      <form className="panel order-form" onSubmit={submit}>
        <div className="field-row">
          <label className="field"><span>발주번호</span>
            <input required maxLength={30} value={poNumber} onChange={(e) => setPoNumber(e.target.value)} placeholder="PO-2026-0018" />
          </label>
          <label className="field"><span>공급사</span>
            <input required maxLength={100} value={supplierName} onChange={(e) => setSupplierName(e.target.value)} />
          </label>
        </div>
        <fieldset>
          <legend>발주 품목 ({lines.length}/50)</legend>
          {lines.map((line, index) => (
            <div className="order-line-fields" key={line.id} role="group" aria-label={`품목 ${index + 1}`}>
              <label className="field"><span>SKU</span>
                <input required maxLength={40} value={line.sku} onChange={(e) => updateLine(line.id, 'sku', e.target.value)} />
              </label>
              <label className="field"><span>품목명</span>
                <input required maxLength={200} value={line.description} onChange={(e) => updateLine(line.id, 'description', e.target.value)} />
              </label>
              <label className="field"><span>수량 (개)</span>
                <input type="number" required min={1} max={1_000_000} step={1} value={line.quantity}
                  onChange={(e) => updateLine(line.id, 'quantity', e.target.value)} />
              </label>
              {lines.length > 1 && (
                <button type="button" className="button button--quiet" aria-label={`품목 ${index + 1} 삭제`}
                  onClick={() => setLines((current) => current.filter(({ id }) => id !== line.id))}>삭제</button>
              )}
            </div>
          ))}
          <button type="button" className="button button--quiet" disabled={lines.length >= 50} onClick={() => {
            const line = blankLine(nextId.current++)
            setLines((current) => [...current, line])
          }}>품목 추가</button>
        </fieldset>
        <div className="actions">
          <ErrorNote error={error} />
          <button className="button button--primary" disabled={busy}>{busy ? '등록 중' : '발주 등록'}</button>
        </div>
      </form>
    </>
  )
}
