import { apiGet, apiPost, apiPut, apiRequest } from '../../api/client'
import type { PageQuery, PageResponse, WorkOrderStatus } from '../../api/types'
import type { VisitVehicle } from '../customers/customersApi'
import { search, type SearchVehicleResult } from '../search/searchApi'
import type { OrderCustomer } from '../vehicles/vehiclesApi'

/** `service/dto/WorkOrderEmployeeSummary`: identity and name only. */
export interface OrderEmployee {
  id: number
  fullName: string
}

/**
 * An item of `GET /api/work-orders` as an ADMIN gets it (`StaffWorkOrderResponse`). Only the members the table shows are
 * typed; the vehicle summary is the same `WorkOrderVehicleSummary` the customer card uses.
 */
export interface WorkOrderListItem {
  id: number
  status: WorkOrderStatus
  complaint: string
  intakeDate: string
  customer: OrderCustomer
  vehicle: VisitVehicle
  /** `null` while no mechanic is assigned. */
  mechanic: OrderEmployee | null
  /** The server's total; shown as is, never recomputed. */
  total: number
}

/**
 * The filters of `GET /api/work-orders` in their wire format: `status` is the enum name, `from` and `to` are ISO-8601
 * instants (both inclusive), the ids are positive. A missing member means "no filter".
 */
export interface WorkOrderApiFilter {
  status?: WorkOrderStatus
  from?: string
  to?: string
  mechanicId?: number
  vehicleId?: number
}

/** The fields the server sorts work orders by (`web/WorkOrderPaging`). */
export const WORK_ORDER_SORT_FIELDS = ['intakeDate', 'status', 'total'] as const

export type WorkOrderSortField = (typeof WORK_ORDER_SORT_FIELDS)[number]

/** Paged, filtered work orders; the server narrows them to what the caller may see and ANDs the filters. */
export function listWorkOrders(
  filter: WorkOrderApiFilter,
  query: PageQuery,
  signal?: AbortSignal,
): Promise<PageResponse<WorkOrderListItem>> {
  return apiGet<PageResponse<WorkOrderListItem>>(
    '/api/work-orders',
    {
      status: filter.status,
      from: filter.from,
      to: filter.to,
      mechanicId: filter.mechanicId,
      vehicleId: filter.vehicleId,
      page: query.page,
      size: query.size,
      sort: query.sort,
    },
    signal,
  )
}

/** The members of `service/dto/EmployeeResponse` the mechanic filter needs. */
export interface MechanicOption {
  id: number
  fullName: string
  active: boolean
}

/** The server's page cap; a station with more mechanics than this still lists the first 100 by name. */
export const MECHANIC_OPTIONS_SIZE = 100

/**
 * Every MECHANIC employee by name, active or not: orders of a mechanic who has since been deactivated are still worth
 * filtering for.
 */
export function listMechanics(signal?: AbortSignal): Promise<PageResponse<MechanicOption>> {
  return apiGet<PageResponse<MechanicOption>>(
    '/api/employees',
    { role: 'MECHANIC', page: 0, size: MECHANIC_OPTIONS_SIZE, sort: 'fullName' },
    signal,
  )
}

/** A live vehicle found by `GET /api/search` (`service/dto/SearchVehicleResult`). */
export type VehicleCandidate = SearchVehicleResult

export const VEHICLE_SEARCH_SIZE = 10

/** Live vehicles whose plate or VIN starts with the text (`GET /api/search`, 2 to 100 characters); the vehicle half only. */
export async function findVehicles(text: string, signal?: AbortSignal): Promise<PageResponse<VehicleCandidate>> {
  const result = await search(text, { page: 0, size: VEHICLE_SEARCH_SIZE }, signal)
  return result.vehicles
}

/** Only active mechanics can be assigned to an order (`GET /api/employees?role=MECHANIC&active=true`). */
export function listActiveMechanics(signal?: AbortSignal): Promise<PageResponse<MechanicOption>> {
  return apiGet<PageResponse<MechanicOption>>(
    '/api/employees',
    { role: 'MECHANIC', active: true, page: 0, size: MECHANIC_OPTIONS_SIZE, sort: 'fullName' },
    signal,
  )
}

export type LineItemKind = 'SERVICE' | 'PART'

/**
 * `service/dto/LineItemResponse`, a line as ADMIN and MECHANIC see it. `serviceId` is set for a service line and
 * `partId` for a part line; `code` is the service code or the part SKU. Money and quantities arrive as JSON numbers.
 */
export interface LineItem {
  id: number
  kind: LineItemKind
  serviceId: number | null
  partId: number | null
  code: string
  name: string
  quantity: number
  unitPrice: number
  lineTotal: number
  performer: OrderEmployee | null
  performedAt: string
}

/** `service/dto/StaffWorkOrderDetailResponse`: what `GET`, `POST`, `PUT` of an order and every line change return. */
export interface WorkOrderDetail {
  id: number
  status: WorkOrderStatus
  complaint: string | null
  intakeDate: string
  customer: OrderCustomer
  vehicle: VisitVehicle
  advisor: OrderEmployee | null
  mechanic: OrderEmployee | null
  diagnosticNotes: string | null
  lineItems: LineItem[]
  /** The value of record, computed by the server. */
  total: number
  /** Total minus payments; negative when overpaid. */
  outstandingBalance: number
  startedAt: string | null
  readyAt: string | null
  createdAt: string
}

/** `service/dto/WorkOrderCreateRequest`; the order starts as an Appointment with total 0.00 and the caller as advisor. */
export interface WorkOrderCreateRequest {
  customerId: number
  vehicleId: number
  complaint: string | null
  mechanicId: number | null
}

/** `service/dto/WorkOrderUpdateRequest`: replaces both fields; customer and vehicle never change. */
export interface WorkOrderUpdateRequest {
  complaint: string | null
  mechanicId: number | null
}

/**
 * `service/dto/LineItemCreateRequest`: exactly one of `serviceId` and `partId`. `unitPrice` is an ADMIN-only override;
 * without it the server takes the price-list price at that moment.
 */
export interface LineItemCreateRequest {
  serviceId?: number
  partId?: number
  quantity: number
  unitPrice?: number
}

/** `service/dto/LineItemUpdateRequest`: an omitted `unitPrice` keeps the stored price. */
export interface LineItemUpdateRequest {
  quantity: number
  unitPrice?: number
}

/**
 * `service/dto/MechanicPartResponse`, the part members both staff roles receive. Mechanic-facing code uses this type and
 * never the admin `Part`, which declares a purchase price a mechanic does not get.
 */
export interface PartOption {
  id: number
  sku: string
  name: string
  salePrice: number
  active: boolean
}

/** The server's page cap; the pickers offer the first 100 active entries by name. */
export const PRICE_LIST_OPTIONS_SIZE = 100

/** Active parts by name for the line item picker (ADMIN and MECHANIC). */
export function listPartOptions(signal?: AbortSignal): Promise<PageResponse<PartOption>> {
  return apiGet<PageResponse<PartOption>>(
    '/api/parts',
    { active: true, page: 0, size: PRICE_LIST_OPTIONS_SIZE, sort: 'name' },
    signal,
  )
}

function orderPath(id: number): string {
  return `/api/work-orders/${String(id)}`
}

function linePath(orderId: number, lineId?: number): string {
  return lineId === undefined ? `${orderPath(orderId)}/line-items` : `${orderPath(orderId)}/line-items/${String(lineId)}`
}

export function getWorkOrder(id: number, signal?: AbortSignal): Promise<WorkOrderDetail> {
  return apiGet<WorkOrderDetail>(orderPath(id), undefined, signal)
}

export function createWorkOrder(request: WorkOrderCreateRequest): Promise<WorkOrderDetail> {
  return apiPost<WorkOrderDetail>('/api/work-orders', request)
}

export function updateWorkOrder(id: number, request: WorkOrderUpdateRequest): Promise<WorkOrderDetail> {
  return apiPut<WorkOrderDetail>(orderPath(id), request)
}

export function addLineItem(orderId: number, request: LineItemCreateRequest): Promise<WorkOrderDetail> {
  return apiPost<WorkOrderDetail>(linePath(orderId), request)
}

export function updateLineItem(orderId: number, lineId: number, request: LineItemUpdateRequest): Promise<WorkOrderDetail> {
  return apiPut<WorkOrderDetail>(linePath(orderId, lineId), request)
}

/** The server answers 200 with the order detail (not 204), so the new total arrives with it. */
export function deleteLineItem(orderId: number, lineId: number): Promise<WorkOrderDetail> {
  return apiRequest<WorkOrderDetail>(linePath(orderId, lineId), { method: 'DELETE' })
}

/** `domain/workorder/TransitionKind`: what kind of move an edge of the state machine is. */
export type TransitionKind = 'FORWARD' | 'CANCEL' | 'HOLD' | 'RESUME' | 'ROLLBACK'

/**
 * `service/dto/AllowedTransitionResponse`: a move the caller's role may take from the current status, in state-machine
 * order. `blockedReason` is set while a guard fails (it equals the `detail` of the 409 the move would get).
 */
export interface AllowedTransition {
  to: WorkOrderStatus
  kind: TransitionKind
  requiresReason: boolean
  blockedReason: string | null
}

/** `service/dto/TransitionRequestDto`; `reason` is required (non-blank, at most 1000 characters) where the edge says so. */
export interface TransitionRequest {
  to: WorkOrderStatus
  reason?: string
}

/** The audit reason column holds 1000 characters; the server refuses a longer reason with 400. */
export const REASON_MAX = 1000

/** Unpaged on purpose: bounded by the 13 edges of the state machine. A customer gets `[]`. */
export function listAllowedTransitions(orderId: number, signal?: AbortSignal): Promise<AllowedTransition[]> {
  return apiGet<AllowedTransition[]>(`${orderPath(orderId)}/allowed-transitions`, undefined, signal)
}

/** Moves the order; the answer is the order detail in its new status. */
export function transitionWorkOrder(orderId: number, request: TransitionRequest): Promise<WorkOrderDetail> {
  return apiPost<WorkOrderDetail>(`${orderPath(orderId)}/transitions`, request)
}

/** `service/dto/StaffPaymentResponse`; `recordedBy` is the username of the login that recorded the payment. */
export interface Payment {
  id: number
  amount: number
  paidAt: string
  recordedBy: string
}

/** `service/dto/PaymentChangeResponse`: the payment concerned and the order with its new outstanding balance. */
export interface PaymentChange {
  payment: Payment
  order: WorkOrderDetail
}

function paymentPath(orderId: number, paymentId?: number): string {
  return paymentId === undefined ? `${orderPath(orderId)}/payments` : `${orderPath(orderId)}/payments/${String(paymentId)}`
}

/** The order's payments, newest first by default (`paidAt,desc`); ADMIN and the order's customer only. */
export function listPayments(orderId: number, query: PageQuery, signal?: AbortSignal): Promise<PageResponse<Payment>> {
  return apiGet<PageResponse<Payment>>(paymentPath(orderId), { page: query.page, size: query.size, sort: query.sort }, signal)
}

/** ADMIN, Ready only; the amount must be above 0 and at most the outstanding balance (409 otherwise). */
export function recordPayment(orderId: number, amount: number): Promise<PaymentChange> {
  return apiPost<PaymentChange>(paymentPath(orderId), { amount })
}

/** ADMIN, Ready only; lowering is always accepted, raising only up to the total minus the other payments. */
export function updatePayment(orderId: number, paymentId: number, amount: number): Promise<PaymentChange> {
  return apiPut<PaymentChange>(paymentPath(orderId, paymentId), { amount })
}

/** ADMIN, Ready only; the reason (1 to 1000 characters) is stored in the audit log. Answers 200 with the new balance. */
export function deletePayment(orderId: number, paymentId: number, reason: string): Promise<PaymentChange> {
  return apiRequest<PaymentChange>(paymentPath(orderId, paymentId), { method: 'DELETE', query: { reason } })
}
