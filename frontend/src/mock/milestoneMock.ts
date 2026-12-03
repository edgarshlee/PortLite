/**
 * 백엔드 B1~B4 전까지 쓰는 마일스톤 mock(api.md 2~7장). VITE_MILESTONE_MOCK=1일 때만 main.tsx가 불러온다.
 * 실제 백엔드의 선적 응답에 milestones가 없으면 plan.md 8장 backfill 규칙으로 채우고, 변경 API는 메모리에서 처리한다.
 * 응답에 milestones가 이미 있으면(백엔드 준비됨) 아무것도 하지 않는다. F5에서 이 파일과 main.tsx의 import 한 줄을 지운다.
 */
import { loadSession, type Shipment } from '../api'
import { MILESTONE_CODES, type DelayReason, type Milestone, type MilestoneChange, type MilestoneCode } from '../milestones'

const HOUR = 3600_000
const THRESHOLD = 24 * HOUR
type Raw = Pick<Milestone, 'code' | 'originalPlannedAt' | 'plannedAt' | 'actualAt' | 'updatedSource' | 'updatedBy' | 'updatedByRole' | 'updatedAt' | 'reasonCode' | 'note'>
interface Entry { base: Shipment; raw: Raw[]; doc: string | null; cargo: string | null; changes: MilestoneChange[] }

const store = new Map<number, Entry>()
let changeId = 100
const t = (iso: string | null) => (iso ? new Date(iso).getTime() : 0)
const iso = (ms: number) => new Date(ms).toISOString()
const blank = (code: MilestoneCode): Raw => ({ code, originalPlannedAt: null, plannedAt: null, actualAt: null, updatedSource: null, updatedBy: null, updatedByRole: null, updatedAt: null, reasonCode: null, note: null })

function seed(base: Shipment, demo: boolean): Entry {
  const etd = `${base.plannedEtd}T00:00:00Z`
  const system = { updatedSource: 'SYSTEM' as const, updatedAt: base.createdAt }
  const raw = MILESTONE_CODES.map(blank)
  Object.assign(raw[0], system, { originalPlannedAt: base.createdAt, plannedAt: base.createdAt, actualAt: base.createdAt })
  Object.assign(raw[3], system, { originalPlannedAt: etd, plannedAt: etd, actualAt: base.status === 'DEPARTED' || base.status === 'ARRIVED' ? etd : null })
  Object.assign(raw[4], system, { originalPlannedAt: base.originalEta, plannedAt: base.latestEta, actualAt: base.status === 'ARRIVED' ? base.latestEta : null })
  const entry: Entry = { base, raw, doc: null, cargo: null, changes: [] }
  const log = (subject: MilestoneChange['subject'], changeType: MilestoneChange['changeType'], afterAt: string, source: 'SYSTEM' | 'MANUAL', reasonCode: DelayReason | null = null, beforeAt: string | null = null) =>
    entry.changes.unshift({ id: changeId++, subject, changeType, beforeAt, afterAt, reasonCode, note: null, source, changedBy: source === 'MANUAL' ? 3 : null, changedByRole: source === 'MANUAL' ? 'OPERATOR' : null, changedAt: base.createdAt })
  log('BOOKING_CONFIRMED', 'ACTUAL', base.createdAt, 'SYSTEM')
  log('DEPARTURE', 'PLAN', etd, 'SYSTEM')
  log('ARRIVAL', 'PLAN', base.originalEta, 'SYSTEM')
  if (demo) {
    // plan.md 13장 선적 1과 같은 모습: 공급사 출고 OVERDUE + 마감 임박
    const now = Date.now()
    Object.assign(raw[1], { originalPlannedAt: iso(now - 5 * 24 * HOUR), plannedAt: iso(now - 3 * 24 * HOUR), updatedSource: 'MANUAL', updatedBy: 3, updatedByRole: 'OPERATOR', updatedAt: iso(now - 4 * 24 * HOUR), reasonCode: 'SUPPLIER_DELAY', note: '원자재 입고 지연, 공급사 회신 대기' })
    log('CARGO_READY', 'PLAN', raw[1].originalPlannedAt!, 'MANUAL')
    log('CARGO_READY', 'PLAN', raw[1].plannedAt!, 'MANUAL', 'SUPPLIER_DELAY', raw[1].originalPlannedAt)
    entry.doc = iso(now + 26 * HOUR)
    entry.cargo = iso(now + 50 * HOUR)
  }
  return entry
}

function view(e: Entry): Shipment {
  const now = Date.now()
  const cancelled = e.base.status === 'CANCELLED'
  const lastDone = e.raw.map((m) => !!m.actualAt).lastIndexOf(true)
  const milestones: Milestone[] = e.raw.map((m, i) => ({
    ...m,
    state: m.actualAt ? 'DONE' : i < lastDone ? 'SKIPPED' : m.plannedAt && now > t(m.plannedAt) + THRESHOLD ? 'OVERDUE' : 'UPCOMING',
    late: !!m.actualAt && !!m.originalPlannedAt && t(m.actualAt) > t(m.originalPlannedAt) + THRESHOLD,
    editable: !cancelled && m.code !== 'BOOKING_CONFIRMED',
    undoable: !cancelled && i === lastDone && m.updatedSource === 'MANUAL',
  }))
  const arrival = e.raw[4]
  const status = cancelled ? 'CANCELLED' : arrival.actualAt ? 'ARRIVED' : e.raw[3].actualAt ? 'DEPARTED' : 'BOOKED'
  const delayed = (status === 'BOOKED' || status === 'DEPARTED') && t(arrival.plannedAt) > t(arrival.originalPlannedAt) + THRESHOLD
  return { ...e.base, status, delayed, latestEta: arrival.plannedAt ?? e.base.latestEta, docCutoffAt: e.doc, cargoCutoffAt: e.cargo, milestones }
}

function entryFor(base: Shipment): Entry {
  const existing = store.get(base.id)
  if (existing) return existing
  const entry = seed(base, store.size === 0 && base.status === 'BOOKED')
  store.set(base.id, entry)
  return entry
}

const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
const problem = (status: number, code: string | undefined, detail: string) => json(status, { status, code, detail })

function mutate(e: Entry, code: MilestoneCode | null, action: string, body: Record<string, string | null>): Response {
  const user = loadSession()?.user
  if (user?.role !== 'OPERATOR') return problem(403, undefined, '권한 없음')
  if (e.base.status === 'CANCELLED') return problem(409, 'SHIPMENT_CANCELLED', `취소된 선적은 바꿀 수 없습니다: ${e.base.shipmentNo}`)
  const now = Date.now()
  const record = (subject: MilestoneChange['subject'], changeType: MilestoneChange['changeType'], beforeAt: string | null, afterAt: string | null) =>
    e.changes.unshift({ id: changeId++, subject, changeType, beforeAt, afterAt, reasonCode: (body.reasonCode as DelayReason) ?? null, note: body.note ?? null, source: 'MANUAL', changedBy: user.id, changedByRole: 'OPERATOR', changedAt: iso(now) })
  if (action === 'cutoffs') {
    if (e.doc !== body.docCutoffAt) record('DOC_CUTOFF', 'PLAN', e.doc, body.docCutoffAt ?? null)
    if (e.cargo !== body.cargoCutoffAt) record('CARGO_CUTOFF', 'PLAN', e.cargo, body.cargoCutoffAt ?? null)
    e.doc = body.docCutoffAt ?? null
    e.cargo = body.cargoCutoffAt ?? null
    return json(200, view(e))
  }
  const m = e.raw.find((r) => r.code === code)
  if (!m) return problem(400, undefined, '모르는 단계')
  const label = `${e.base.shipmentNo} ${m.code}`
  const needReason = () => !body.reasonCode || (body.reasonCode === 'OTHER' && !body.note)
  const touch = () => Object.assign(m, { updatedSource: 'MANUAL', updatedBy: user.id, updatedByRole: 'OPERATOR', updatedAt: iso(now), reasonCode: body.reasonCode ?? null, note: body.note ?? null })
  if (action === 'undo') {
    if (!view(e).milestones.find((x) => x.code === code)?.undoable) return problem(409, 'MILESTONE_UNDO_NOT_ALLOWED', `되돌릴 수 없는 단계입니다: ${label}`)
    if (!body.note) return problem(400, undefined, '메모 필요')
    record(m.code, 'UNDO', m.actualAt, null)
    touch()
    m.actualAt = null
    return json(200, view(e))
  }
  if (m.code === 'BOOKING_CONFIRMED') return problem(409, 'MILESTONE_NOT_EDITABLE', `부킹 승인은 시스템 기록이라 바꿀 수 없습니다: ${e.base.shipmentNo}`)
  if (action === 'plan') {
    const at = body.plannedAt!
    if (m.actualAt) return problem(409, 'MILESTONE_ALREADY_DONE', `이미 완료된 단계의 예정일은 바꿀 수 없습니다: ${label}`)
    if (t(at) === t(m.plannedAt)) return json(200, view(e))
    if (m.plannedAt && t(at) > t(m.plannedAt) && needReason()) return problem(422, 'DELAY_REASON_REQUIRED', `예정일을 늦추려면 지연 사유가 필요합니다: ${label}`)
    record(m.code, 'PLAN', m.plannedAt, at)
    touch()
    m.plannedAt = at
    m.originalPlannedAt ??= at
    return json(200, view(e))
  }
  const at = body.actualAt!
  if (t(at) === t(m.actualAt)) return json(200, view(e))
  if (t(at) > now) return problem(422, 'ACTUAL_IN_FUTURE', `실제 시각은 미래일 수 없습니다: ${label}`)
  if (m.originalPlannedAt && t(at) > t(m.originalPlannedAt) + THRESHOLD && needReason()) return problem(422, 'DELAY_REASON_REQUIRED', `최초 예정보다 24시간 넘게 늦은 완료는 지연 사유가 필요합니다: ${label}`)
  record(m.code, 'ACTUAL', m.actualAt, at)
  touch()
  m.actualAt = at
  return json(200, view(e))
}

const realFetch = window.fetch.bind(window)

window.fetch = async (input, init) => {
  const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, location.origin)
  const match = url.pathname.match(/^\/api\/shipments(?:\/(\d+))?(?:\/(milestones\/(\w+)\/(plan|actual|undo)|cutoffs|milestone-changes|cancel))?$/)
  if (!match) return realFetch(input, init)
  const [, id, sub, code, action] = match
  const method = init?.method ?? 'GET'
  // 상세·목록·취소는 실제 백엔드로 보내고, milestones가 없을 때만 채운다
  if (!sub || sub === 'cancel') {
    const response = await realFetch(input, init)
    if (!response.ok) return response
    const body = await response.json()
    const list: Shipment[] = Array.isArray(body) ? body : [body]
    if (list.some((s) => 'milestones' in s)) return json(response.status, body)
    const viewed = list.map((s) => {
      const entry = entryFor(s)
      entry.base = s
      return view(entry)
    })
    return json(response.status, Array.isArray(body) ? viewed : viewed[0])
  }
  const real = await realFetch(`/api/shipments/${id}`, { headers: init?.headers })
  if (!real.ok) return real
  const base: Shipment = await real.json()
  if ('milestones' in base) return realFetch(input, init)
  const entry = entryFor(base)
  entry.base = base
  if (sub === 'milestone-changes') return json(200, entry.changes)
  return mutate(entry, (code as MilestoneCode) ?? null, action ?? 'cutoffs', method === 'GET' ? {} : JSON.parse(String(init?.body ?? '{}')))
}
