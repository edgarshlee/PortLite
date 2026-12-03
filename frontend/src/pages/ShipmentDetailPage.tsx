import { useId, useReducer, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { Link, useParams } from 'react-router'
import { api, type ApiError, type Shipment } from '../api'
import { useAuth } from '../auth'
import { CutoffBox, DelayBadge, ErrorNote, Icon, Lane, Loading, Milestones, StatusBadge } from '../components'
import { useApi } from '../hooks'
import { fullDateTime, inputToInstant, isDelayed, milestoneSteps, rescheduledFrom, toInputValue } from '../milestoneView'
import {
  DELAY_REASON_LABELS, MILESTONE_LABELS, type ChangeSubject, type DelayReason, type Milestone, type MilestoneChange,
} from '../milestones'
import { detailReducer, editAllowed, initialDetail, STALE_CODES, type Edit } from '../shipmentDetail'

const SUBJECT_LABELS: Record<ChangeSubject, string> = { ...MILESTONE_LABELS, DOC_CUTOFF: '서류 마감', CARGO_CUTOFF: '반입 마감' }
const KIND_LABELS = { plan: '예정 변경', actual: '실제 기록', undo: '되돌리기' }
const DAY = 24 * 60 * 60 * 1000

export function ShipmentDetailPage() {
  const { id } = useParams()
  const { user } = useAuth()
  const fetched = useApi<Shipment>(`/api/shipments/${id}`)
  const changes = useApi<MilestoneChange[]>(`/api/shipments/${id}/milestone-changes`)
  const [{ saved, edit: opened, notice, error }, dispatch] = useReducer(detailReducer, initialDetail)
  // 변경 API가 돌려준 최신 선적. 다른 선적으로 이동하면 버린다
  const shipment = saved && String(saved.id) === id ? saved : fetched.data
  const isOperator = user?.role === 'OPERATOR'
  // 다시 받은 선적에서 더 이상 할 수 없는 작업이면(다른 운영자가 먼저 바꿈) 폼을 닫는다
  const edit = opened && shipment && editAllowed(opened, shipment) ? opened : null

  function done(next: Shipment, message: string) {
    dispatch({ type: 'done', shipment: next, message })
    changes.reload()
  }

  function stale(err: ApiError) {
    dispatch({ type: 'stale', error: err })
    fetched.reload()
    changes.reload()
  }

  const startEdit = (next: Edit) => dispatch({ type: 'start', edit: next })
  const close = () => dispatch({ type: 'close' })

  if (!shipment) {
    return (
      <>
        <ErrorNote error={fetched.error} />
        {fetched.loading && <Loading label="선적을 불러오는 중입니다." rows={6} />}
        {fetched.error && <Link className="button" to="/shipments">선적 목록</Link>}
      </>
    )
  }

  const steps = milestoneSteps(shipment.milestones)
  const editable = isOperator && shipment.status !== 'CANCELLED'

  return (
    <div className="shipment-detail">
      <header className="page-header">
        <div>
          <h1 className="code">{shipment.shipmentNo}</h1>
          <p className="page-description">선사 참조 {shipment.carrierBookingRef} · <Link to={`/bookings/${shipment.bookingId}/allocations`}>부킹 품목 배정</Link></p>
        </div>
        <div className="page-actions">
          <StatusBadge status={shipment.status} />
          {isDelayed(shipment) && <DelayBadge />}
          <Link className="button button--small" to="/shipments">선적 목록</Link>
        </div>
      </header>

      {notice && <p className="notice" role="status">{notice}</p>}
      <ErrorNote error={error} />

      <section className="panel shipment-summary" aria-label="운송 요약">
        <Lane pol={shipment.pol} pod={shipment.pod} />
        <Milestones shipment={shipment} />
        <CutoffBox shipment={shipment} />
        {editable && edit?.kind !== 'cutoffs' && <button type="button" className="button button--small" onClick={() => startEdit({ kind: 'cutoffs' })}>마감 변경</button>}
        {editable && edit?.kind === 'cutoffs' && <CutoffsForm shipment={shipment} onDone={done} onStale={stale} onCancel={close} />}
      </section>

        <section className="panel" aria-labelledby="milestone-title">
          <div className="panel-head">
            <h2 id="milestone-title">마일스톤</h2>
            <span className="caption">시각은 UTC · 예정일이 24시간 넘게 지나도 완료 기록이 없으면 지연</span>
          </div>
          <div className="table-scroll">
            <table className="table milestone-table">
              <thead>
                <tr>
                  <th scope="col">단계</th>
                  <th scope="col">예정</th>
                  <th scope="col">실제</th>
                  <th scope="col">마지막 변경</th>
                  {editable && <th scope="col"><span className="sr-only">작업</span></th>}
                </tr>
              </thead>
              <tbody>
                {steps.map(({ milestone: m, label, state, skipped }) => {
                  const from = rescheduledFrom(m)
                  const open = edit && edit.kind !== 'cutoffs' && edit.code === m.code ? edit : null
                  return (
                    <MilestoneRows key={m.code} open={!!open} colSpan={editable ? 5 : 4} form={open && (
                      <MilestoneForm key={`${m.code}-${open.kind}`} shipment={shipment} milestone={m} kind={open.kind}
                        onDone={done} onStale={stale} onCancel={close} />
                    )}>
                      <th scope="row">
                        <span className="step-name" data-state={state}>{label}</span>
                        {state === 'late' && <div className="late-mark">지연 · 완료 기록 없음</div>}
                        {skipped && <div className="meta">기록 없음</div>}
                      </th>
                      <td className="num">
                        {m.plannedAt ? fullDateTime(m.plannedAt) : <span className="meta">없음</span>}
                        {from && <div className="meta">최초 {from}</div>}
                      </td>
                      <td className="num">
                        {m.actualAt ? fullDateTime(m.actualAt) : <span className="meta">—</span>}
                        {m.late && <div className="late-mark">최초 예정보다 늦음</div>}
                      </td>
                      <td><LastChange m={m} /></td>
                      {editable && (
                        <td>
                          <div className="row-actions">
                          {m.editable && !m.actualAt && <button type="button" className="button button--small" aria-label={`${label} 예정 변경`} onClick={() => startEdit({ kind: 'plan', code: m.code })}>예정 변경</button>}
                          {m.editable && <button type="button" className="button button--small" aria-label={`${label} ${m.actualAt ? '실제 정정' : '실제 기록'}`} onClick={() => startEdit({ kind: 'actual', code: m.code })}>{m.actualAt ? '실제 정정' : '실제 기록'}</button>}
                          {m.undoable && <button type="button" className="button button--small" aria-label={`${label} 되돌리기`} onClick={() => startEdit({ kind: 'undo', code: m.code })}>되돌리기</button>}
                          </div>
                        </td>
                      )}
                    </MilestoneRows>
                  )
                })}
              </tbody>
            </table>
          </div>
        </section>


      <section className="panel" aria-labelledby="history-title">
        <div className="panel-head">
          <h2 id="history-title">변경 이력</h2>
          <span className="caption">최신순</span>
        </div>
        <ErrorNote error={changes.error} />
        {changes.loading && <Loading label="변경 이력을 불러오는 중입니다." />}
        {changes.data?.length === 0 && <p className="meta">변경 이력이 없습니다.</p>}
        {changes.data && changes.data.length > 0 && (
          <ol className="history">
            {changes.data.map((c) => <HistoryItem key={c.id} change={c} />)}
          </ol>
        )}
      </section>
    </div>
  )
}

function MilestoneRows({ open, colSpan, form, children }: { open: boolean; colSpan: number; form: ReactNode; children: ReactNode }) {
  return (
    <>
      <tr className={open ? 'is-editing' : undefined}>{children}</tr>
      {open && <tr className="edit-row"><td colSpan={colSpan}>{form}</td></tr>}
    </>
  )
}

const who = (source: string | null, role: string | null) =>
  source === 'MANUAL' ? (role === 'OPERATOR' ? '운영자' : '화주') : source === 'CARRIER' ? '선사' : '시스템'

function LastChange({ m }: { m: Milestone }) {
  if (!m.updatedAt) return <span className="meta">—</span>
  return (
    <>
      <span>{who(m.updatedSource, m.updatedByRole)} {fullDateTime(m.updatedAt).slice(5)}</span>
      {(m.reasonCode || m.note) && (
        <div className="meta">{[m.reasonCode && DELAY_REASON_LABELS[m.reasonCode], m.note].filter(Boolean).join(' · ')}</div>
      )}
    </>
  )
}

function HistoryItem({ change: c }: { change: MilestoneChange }) {
  const type = c.changeType === 'UNDO' ? '실제 기록 취소' : c.changeType === 'ACTUAL' ? (c.beforeAt ? '실제 정정' : '실제 기록') : (c.beforeAt ? '예정 변경' : '예정 입력')
  const value = (at: string | null) => (at ? fullDateTime(at) : '없음')
  return (
    <li>
      <div className="history-main">
        <b>{SUBJECT_LABELS[c.subject]}</b> {type}
        <span className="num"> {c.beforeAt || c.changeType === 'UNDO' ? `${value(c.beforeAt)} → ${value(c.afterAt)}` : value(c.afterAt)}</span>
      </div>
      <p className="meta">
        {[`${who(c.source, c.changedByRole)} ${fullDateTime(c.changedAt)}`, c.reasonCode && DELAY_REASON_LABELS[c.reasonCode], c.note].filter(Boolean).join(' · ')}
      </p>
    </li>
  )
}

interface FormProps {
  shipment: Shipment
  onDone: (shipment: Shipment, message: string) => void
  onStale: (error: ApiError) => void
  onCancel: () => void
}

/** 저장 요청 공통: busy와 폼 안 오류. 서버 상태가 바뀐 409는 페이지로 올려 다시 받은 뒤에도 사유가 남게 한다. */
function useSubmit({ onDone, onStale }: Pick<FormProps, 'onDone' | 'onStale'>) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<ApiError | null>(null)
  async function submit(path: string, method: string, body: unknown, message: string) {
    setBusy(true)
    setError(null)
    try {
      onDone(await api<Shipment>(path, { method, body }), message)
    } catch (e) {
      const err = e as ApiError
      if (err.code && STALE_CODES.includes(err.code)) onStale(err)
      else setError(err)
      return err
    } finally {
      setBusy(false)
    }
  }
  return { busy, error, submit }
}

function MilestoneForm({ shipment, milestone: m, kind, ...props }: FormProps & { milestone: Milestone; kind: 'plan' | 'actual' | 'undo' }) {
  const formId = useId()
  const label = MILESTONE_LABELS[m.code]
  const [at, setAt] = useState(() => toInputValue(kind === 'plan' ? m.plannedAt : (m.actualAt ?? new Date().toISOString())))
  const [reason, setReason] = useState<DelayReason | ''>('')
  const [note, setNote] = useState('')
  const [tried, setTried] = useState(false)
  const { busy, error, submit } = useSubmit(props)
  const formRef = useRef<HTMLFormElement>(null)

  const current = kind === 'plan' ? m.plannedAt : kind === 'actual' ? m.actualAt : null
  const instant = inputToInstant(at, current)
  // plan.md 3장 사유 규칙을 미리 알려 준다. 최종 판단은 서버(422)
  const reasonNeeded = kind === 'plan'
    ? !!(instant && m.plannedAt && new Date(instant).getTime() > new Date(m.plannedAt).getTime())
    : kind === 'actual' && !!(instant && m.originalPlannedAt && new Date(instant).getTime() > new Date(m.originalPlannedAt).getTime() + DAY)
  const errors = {
    at: kind !== 'undo' && !at ? '일시를 입력하세요.'
      : current && instant && new Date(instant).getTime() === new Date(current).getTime() ? '지금 값과 같습니다. 바꿀 일시를 넣으세요.'
      : kind === 'actual' && instant && new Date(instant) > new Date() ? '실제 일시는 지금 이후일 수 없습니다. 지난 시각을 넣으세요.' : '',
    reason: reasonNeeded && !reason ? (kind === 'plan' ? '예정일을 늦추려면 지연 사유를 고르세요.' : '최초 예정보다 24시간 넘게 늦었습니다. 지연 사유를 고르세요.') : '',
    note: kind === 'undo' && !note.trim() ? '왜 되돌리는지 적으세요.' : reason === 'OTHER' && !note.trim() ? '사유가 기타면 메모를 적으세요.' : '',
  }
  const serverField = error?.code === 'DELAY_REASON_REQUIRED' ? 'reason' : error?.code === 'ACTUAL_IN_FUTURE' ? 'at' : null
  const invalid = (field: keyof typeof errors) => (tried && !!errors[field]) || serverField === field

  async function save(event: FormEvent) {
    event.preventDefault()
    setTried(true)
    // 렌더 전이라 aria-invalid가 아직 없으므로 검증 결과로 첫 오류 칸을 찾는다
    const first = (['at', 'reason', 'note'] as const).find((field) => errors[field])
    if (first) {
      formRef.current?.querySelector<HTMLElement>(`[name="${first === 'reason' ? 'reasonCode' : first}"]`)?.focus()
      return
    }
    const base = `/api/shipments/${shipment.id}/milestones/${m.code}`
    const trimmed = note.trim() || null
    const err = kind === 'undo'
      ? await submit(`${base}/undo`, 'POST', { note: note.trim() }, `${label} 실제 기록을 되돌렸습니다.`)
      : kind === 'plan'
        ? await submit(`${base}/plan`, 'POST', { plannedAt: instant, reasonCode: reason || null, note: trimmed }, `${label} 예정을 저장했습니다.`)
        : await submit(`${base}/actual`, 'POST', { actualAt: instant, reasonCode: reason || null, note: trimmed }, `${label} 실제 일시를 기록했습니다.`)
    if (err?.code === 'DELAY_REASON_REQUIRED') formRef.current?.querySelector<HTMLElement>('select')?.focus()
  }

  const fieldError = (field: keyof typeof errors) => invalid(field) && errors[field] && (
    <span className="field-error" id={`${formId}-${field}-error`}><Icon name="alert" small />{errors[field]}</span>
  )

  return (
    <form ref={formRef} className="milestone-form" onSubmit={save} noValidate aria-labelledby={`${formId}-title`}>
      <h3 id={`${formId}-title`}>{label} {KIND_LABELS[kind]}</h3>
      {kind === 'undo' && <p className="meta">{fullDateTime(m.actualAt!)} 실제 기록을 지웁니다. 출항·도착이면 선적 상태도 함께 되돌아갑니다.</p>}
      <ErrorNote error={error} />
      <div className="field-row">
        {kind !== 'undo' && (
          <label className="field">
            <span>{kind === 'plan' ? '예정 일시 (UTC)' : '실제 일시 (UTC)'}</span>
            <input type="datetime-local" name="at" required autoFocus value={at} max={kind === 'actual' ? toInputValue(new Date().toISOString()) : undefined}
              aria-invalid={invalid('at') || undefined} aria-describedby={invalid('at') ? `${formId}-at-error` : undefined}
              onChange={(e) => setAt(e.target.value)} />
            {fieldError('at')}
          </label>
        )}
        {kind !== 'undo' && (
          <label className="field">
            <span>지연 사유{reasonNeeded ? ' (필수)' : ''}</span>
            <select name="reasonCode" value={reason} required={reasonNeeded}
              aria-invalid={invalid('reason') || undefined} aria-describedby={invalid('reason') ? `${formId}-reason-error` : undefined}
              onChange={(e) => setReason(e.target.value as DelayReason | '')}>
              <option value="">{reasonNeeded ? '사유를 고르세요' : '사유 없음'}</option>
              {Object.entries(DELAY_REASON_LABELS).map(([code, text]) => <option key={code} value={code}>{text}</option>)}
            </select>
            {fieldError('reason')}
          </label>
        )}
        <label className="field field--wide">
          <span>메모{kind === 'undo' || reason === 'OTHER' ? ' (필수)' : ''}</span>
          <input type="text" name="note" maxLength={500} autoFocus={kind === 'undo'} value={note} required={kind === 'undo' || reason === 'OTHER'}
            aria-invalid={invalid('note') || undefined} aria-describedby={invalid('note') ? `${formId}-note-error` : undefined}
            onChange={(e) => setNote(e.target.value)} />
          {fieldError('note')}
        </label>
      </div>
      <div className="actions">
        <button type="button" className="button" disabled={busy} onClick={props.onCancel}>닫기</button>
        <button className="button button--primary" disabled={busy} aria-busy={busy || undefined}>
          {busy ? <><span className="spinner" aria-hidden="true" />저장 중…</> : kind === 'undo' ? '실제 기록 되돌리기' : kind === 'plan' ? '예정 저장' : '실제 기록 저장'}
        </button>
      </div>
    </form>
  )
}

function CutoffsForm({ shipment, ...props }: FormProps) {
  const [doc, setDoc] = useState(() => toInputValue(shipment.docCutoffAt))
  const [cargo, setCargo] = useState(() => toInputValue(shipment.cargoCutoffAt))
  const { busy, error, submit } = useSubmit(props)

  function save(event: FormEvent) {
    event.preventDefault()
    void submit(`/api/shipments/${shipment.id}/cutoffs`, 'PUT',
      { docCutoffAt: inputToInstant(doc, shipment.docCutoffAt), cargoCutoffAt: inputToInstant(cargo, shipment.cargoCutoffAt) }, '마감을 저장했습니다.')
  }

  return (
    <form className="milestone-form" onSubmit={save} aria-label="마감 변경">
      <ErrorNote error={error} />
      <label className="field">
        <span>서류 마감 (UTC)</span>
        <input type="datetime-local" name="docCutoffAt" autoFocus value={doc} onChange={(e) => setDoc(e.target.value)} />
      </label>
      <label className="field">
        <span>반입 마감 (UTC)</span>
        <input type="datetime-local" name="cargoCutoffAt" value={cargo} onChange={(e) => setCargo(e.target.value)} />
      </label>
      <p className="meta">비워 두면 마감을 지웁니다.</p>
      <div className="actions">
        <button type="button" className="button" disabled={busy} onClick={props.onCancel}>닫기</button>
        <button className="button button--primary" disabled={busy} aria-busy={busy || undefined}>
          {busy ? <><span className="spinner" aria-hidden="true" />저장 중…</> : '마감 저장'}
        </button>
      </div>
    </form>
  )
}
