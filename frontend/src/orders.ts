import type { BookingStatus, Role, ShipmentRef } from './api'

export type PurchaseOrderStatus = 'OPEN' | 'CARGO_READY' | 'CANCELLED'

/** PO 라인이 실린 부킹 하나 */
export interface PoLineAllocation {
  bookingId: number
  bookingNo: string
  bookingStatus: BookingStatus
  shipment: ShipmentRef | null
  quantity: number
}

export interface PoLine {
  id: number
  lineNo: number
  sku: string
  description: string
  quantity: number
  allocatedQuantity: number
  remainingQuantity: number
  allocations: PoLineAllocation[]
}

export interface PurchaseOrder {
  id: number
  poNumber: string
  shipperId: number
  supplierName: string
  status: PurchaseOrderStatus
  cargoReadyDate: string | null
  createdAt: string
  lines: PoLine[]
}

export interface NewPurchaseOrder {
  poNumber: string
  supplierName: string
  lines: { sku: string; description: string; quantity: number }[]
}

export interface CargoReadyRequest {
  cargoReadyDate: string
}

/** 부킹에 배정된 PO 라인 하나 */
export interface AllocatedLine {
  poLineId: number
  poId: number
  poNumber: string
  supplierName: string
  lineNo: number
  sku: string
  description: string
  quantity: number
}

export interface BookingAllocations {
  bookingId: number
  bookingNo: string
  bookingStatus: BookingStatus
  shipment: ShipmentRef | null
  editable: boolean
  /** 마지막 저장자. 배정이 없으면 null */
  updatedBy: number | null
  updatedByRole: Role | null
  updatedAt: string | null
  lines: AllocatedLine[]
}

export interface AllocationRequest {
  lines: { poLineId: number; quantity: number }[]
}

export type OrderErrorCode =
  | 'DUPLICATE_PO_LINE'
  | 'PO_NOT_FOUND'
  | 'BOOKING_NOT_FOUND'
  | 'PO_NUMBER_DUPLICATE'
  | 'PO_CANCELLED'
  | 'PO_HAS_ALLOCATIONS'
  | 'PO_NOT_CARGO_READY'
  | 'ALLOCATION_EXCEEDS_ORDER'
  | 'ALLOCATION_LOCKED'
  | 'PO_LINE_NOT_FOUND'
