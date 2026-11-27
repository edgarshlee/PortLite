import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router'
import { api, type ApiError, type Mode, type Quote } from '../api'
import { ErrorNote, Lane, PageHeader } from '../components'
import { tomorrowUtc } from '../format'
import { usePorts } from '../hooks'

const CONTAINER_TYPES = ['20GP', '40GP', '40HC']

interface ContainerRow {
  containerType: string
  quantity: string
}

export function QuoteNewPage() {
  const ports = [...usePorts().values()]
  const navigate = useNavigate()
  const [pol, setPol] = useState('KRPUS')
  const [pod, setPod] = useState('USLAX')
  const [mode, setMode] = useState<Mode>('FCL')
  const [containers, setContainers] = useState<ContainerRow[]>([{ containerType: '40HC', quantity: '1' }])
  const [cbm, setCbm] = useState('')
  const [weightKg, setWeightKg] = useState('')
  const [etd, setEtd] = useState(() => addWeek())
  const [error, setError] = useState<ApiError | null>(null)
  const [busy, setBusy] = useState(false)

  const unusedTypes = CONTAINER_TYPES.filter((t) => !containers.some((c) => c.containerType === t))

  function updateRow(index: number, patch: Partial<ContainerRow>) {
    setContainers((rows) => rows.map((row, i) => (i === index ? { ...row, ...patch } : row)))
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      const cargo =
        mode === 'FCL'
          ? { containers: containers.map((c) => ({ containerType: c.containerType, quantity: Number(c.quantity) })) }
          : { cbm: Number(cbm), weightKg: Number(weightKg) }
      const quote = await api<Quote>('/api/quotes', { method: 'POST', body: { pol, pod, mode, etd, ...cargo } })
      navigate(`/quotes/${quote.id}`)
    } catch (e) {
      setError(e as ApiError)
      setBusy(false)
    }
  }

  return (
    <>
      <PageHeader title="견적 요청" />
      <form className="panel quote-form" onSubmit={submit}>
        <Lane pol={pol} pod={pod} />

        <div className="field-row">
          <PortSelect label="출발항" value={pol} onChange={setPol} ports={ports} />
          <PortSelect label="도착항" value={pod} onChange={setPod} ports={ports} />
          <label className="field">
            <span>희망 출항일</span>
            <input type="date" required min={tomorrowUtc()} value={etd} onChange={(e) => setEtd(e.target.value)} />
          </label>
        </div>

        <fieldset>
          <legend>운송 방식</legend>
          <div className="segmented">
            {(['FCL', 'LCL'] as const).map((value) => (
              <label key={value}>
                <input type="radio" name="mode" value={value} checked={mode === value} onChange={() => setMode(value)} />
                <span>{value === 'FCL' ? 'FCL 컨테이너 단독' : 'LCL 소량 혼재'}</span>
              </label>
            ))}
          </div>
        </fieldset>

        {mode === 'FCL' ? (
          <fieldset className="containers">
            <legend>컨테이너</legend>
            {containers.map((row, index) => (
              <div className="container-row" key={index}>
                <label className="field">
                  <span>타입</span>
                  <select value={row.containerType} onChange={(e) => updateRow(index, { containerType: e.target.value })}>
                    {CONTAINER_TYPES.filter((t) => t === row.containerType || unusedTypes.includes(t)).map((t) => (
                      <option key={t}>{t}</option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>수량</span>
                  <input type="number" min={1} max={999} required value={row.quantity} onChange={(e) => updateRow(index, { quantity: e.target.value })} />
                </label>
                {containers.length > 1 && (
                  <button type="button" className="button button--quiet" onClick={() => setContainers((rows) => rows.filter((_, i) => i !== index))}>
                    삭제
                  </button>
                )}
              </div>
            ))}
            {unusedTypes.length > 0 && (
              <button
                type="button"
                className="button button--quiet"
                onClick={() => setContainers((rows) => [...rows, { containerType: unusedTypes[0], quantity: '1' }])}
              >
                컨테이너 타입 추가
              </button>
            )}
          </fieldset>
        ) : (
          <div className="field-row">
            <label className="field">
              <span>부피(CBM)</span>
              <input type="number" min={0.001} step={0.001} required value={cbm} onChange={(e) => setCbm(e.target.value)} />
            </label>
            <label className="field">
              <span>총중량(kg)</span>
              <input type="number" min={0.001} step={0.001} required value={weightKg} onChange={(e) => setWeightKg(e.target.value)} />
            </label>
          </div>
        )}

        <ErrorNote error={error} />
        <div className="actions">
          <button className="button button--primary" disabled={busy}>
            견적 받기
          </button>
        </div>
      </form>
    </>
  )
}

function PortSelect({ label, value, onChange, ports }: { label: string; value: string; onChange: (v: string) => void; ports: { code: string; name: string }[] }) {
  return (
    <label className="field">
      <span>{label}</span>
      <select value={value} onChange={(e) => onChange(e.target.value)}>
        {ports.length === 0 && <option value={value}>{value}</option>}
        {ports.map((p) => (
          <option key={p.code} value={p.code}>
            {p.code} {p.name}
          </option>
        ))}
      </select>
    </label>
  )
}

function addWeek() {
  const d = new Date()
  d.setUTCDate(d.getUTCDate() + 7)
  return d.toISOString().slice(0, 10)
}
