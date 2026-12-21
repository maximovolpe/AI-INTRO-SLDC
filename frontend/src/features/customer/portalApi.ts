import { apiGet } from '../../api/client'
import type { PageQuery, PageResponse, WorkOrderStatus } from '../../api/types'
import type { VisitVehicle } from '../customers/customersApi'
import type { OrderCustomer } from '../vehicles/vehiclesApi'
import type { LineItemKind } from '../workorders/workOrdersApi'

/**
 * `service/dto/CustomerWorkOrderResponse`, an order as its customer sees it in a list: names instead of employee ids and
 * no diagnostic notes (the member does not exist in this variant).
 */
export interface CustomerOrder {
  id: number
  status: WorkOrderStatus
  complaint: string | null
  intakeDate: string
  customer: OrderCustomer
  vehicle: VisitVehicle
  advisorName: string | null
  mechanicName: string | null
  /** The server's total; shown as is, never recomputed. */
  total: number
  startedAt: string | null
  readyAt: string | null
  createdAt: string
}

/** `service/dto/CustomerLineItemResponse`: no catalogue ids, the performer by name only. */
export interface CustomerLineItem {
  id: number
  kind: LineItemKind
  code: string
  name: string
  quantity: number
  unitPrice: number
  lineTotal: number
  performerName: string | null
  performedAt: string
}

/** `service/dto/CustomerWorkOrderDetailResponse`: the list members plus the lines and the outstanding balance. */
export interface CustomerOrderDetail extends CustomerOrder {
  lineItems: CustomerLineItem[]
  /** Total minus payments; negative when overpaid. */
  outstandingBalance: number
}

/** `service/dto/CustomerPaymentResponse`: no recording login. */
export interface CustomerPayment {
  id: number
  amount: number
  paidAt: string
}

/**
 * The orders placed under the signed-in customer (`GET /api/customers/{own id}/work-orders`): keyed on the order's own
 * customer, so a vehicle bought from someone else does not bring that person's orders along. Another id is refused (403).
 */
export function listMyOrders(customerId: number, query: PageQuery, signal?: AbortSignal): Promise<PageResponse<CustomerOrder>> {
  return apiGet<PageResponse<CustomerOrder>>(
    `/api/customers/${String(customerId)}/work-orders`,
    { page: query.page, size: query.size, sort: query.sort },
    signal,
  )
}

/** One of the customer's orders; any other id, existing or not, is the same 403. */
export function getMyOrder(id: number, signal?: AbortSignal): Promise<CustomerOrderDetail> {
  return apiGet<CustomerOrderDetail>(`/api/work-orders/${String(id)}`, undefined, signal)
}

/** The payments of one of the customer's orders, newest first by default. */
export function listMyPayments(orderId: number, query: PageQuery, signal?: AbortSignal): Promise<PageResponse<CustomerPayment>> {
  return apiGet<PageResponse<CustomerPayment>>(
    `/api/work-orders/${String(orderId)}/payments`,
    { page: query.page, size: query.size, sort: query.sort },
    signal,
  )
}
