import type { ApiError, Shipment } from './api'
import type { MilestoneCode } from './milestones'

/** 선적 상세에서 열 수 있는 편집 폼 */
export type Edit = { kind: 'plan' | 'actual' | 'undo'; code: MilestoneCode } | { kind: 'cutoffs' }

/** 서버 상태가 이 화면과 달라 생긴 409: 선적을 다시 받아야 고칠 수 있다 */
export const STALE_CODES = ['SHIPMENT_CANCELLED', 'MILESTONE_ALREADY_DONE', 'MILESTONE_UNDO_NOT_ALLOWED', 'MILESTONE_NOT_EDITABLE']

export interface DetailState {
  /** 변경 API가 돌려준 최신 선적. null이면 조회 결과를 쓴다 */
  saved: Shipment | null
  edit: Edit | null
  notice: string
  /** 폼이 닫혀도 남아야 하는 실패(409로 화면을 다시 받은 경우) */
  error: ApiError | null
}

export type DetailAction =
  | { type: 'start'; edit: Edit }
  | { type: 'close' }
  | { type: 'done'; shipment: Shipment; message: string }
  | { type: 'stale'; error: ApiError }

export const initialDetail: DetailState = { saved: null, edit: null, notice: '', error: null }

export function detailReducer(state: DetailState, action: DetailAction): DetailState {
  switch (action.type) {
    case 'start':
      return { ...state, edit: action.edit, notice: '', error: null }
    case 'close':
      return { ...state, edit: null }
    case 'done':
      return { saved: action.shipment, edit: null, notice: action.message, error: null }
    case 'stale':
      // 저장한 응답은 버리고 다시 받는다. 실패 사유는 다시 받은 뒤에도 페이지에 남긴다
      return { ...state, saved: null, notice: '', error: action.error }
  }
}

/** 지금 선적 상태로 그 폼의 작업이 아직 가능한가. 다른 사람이 먼저 바꿨으면 폼을 닫는다. */
export function editAllowed(edit: Edit, shipment: Shipment): boolean {
  if (shipment.status === 'CANCELLED') return false
  if (edit.kind === 'cutoffs') return true
  const m = shipment.milestones.find((x) => x.code === edit.code)
  if (!m) return false
  if (edit.kind === 'undo') return m.undoable
  return m.editable && (edit.kind === 'actual' || !m.actualAt)
}
