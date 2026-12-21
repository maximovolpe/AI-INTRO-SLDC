import { apiDelete, apiGet, apiPost, apiPut } from '../../api/client'
import type { PageQuery, PageResponse, WorkOrderStatus } from '../../api/types'

/** `service/dto/CustomerAccountResponse`: the customer's login; the password hash is never sent. */
export interface CustomerAccount {
  id: number
  username: string
  enabled: boolean
}

/** `service/dto/CustomerResponse`. `GET /api/customers/{id}` also returns a soft-deleted customer (`deleted` true). */
export interface Customer {
  id: number
  fullName: string
  /** Stored normalised: digits with an optional leading `+`. */
  phone: string
  email: string | null
  deleted: boolean
  deletedAt: string | null
  createdAt: string
  account: CustomerAccount | null
}

/** `service/dto/CustomerRequest`, the body of create and of the full-replacement update. An empty email means none. */
export interface CustomerRequest {
  fullName: string
  phone: string
  email: string
}

/** Server limits from `CustomerRequest`, repeated here only for client-side convenience checks. */
export const CUSTOMER_LIMITS = { fullName: 200, phone: 64, email: 254 } as const

const BASE = '/api/customers'

/** Live customers only; the server sorts by `fullName` unless `sort` says otherwise and caps `size` at 100. */
export function listCustomers(query: PageQuery, signal?: AbortSignal): Promise<PageResponse<Customer>> {
  return apiGet<PageResponse<Customer>>(BASE, { page: query.page, size: query.size, sort: query.sort }, signal)
}

export function getCustomer(id: number, signal?: AbortSignal): Promise<Customer> {
  return apiGet<Customer>(`${BASE}/${String(id)}`, undefined, signal)
}

export function createCustomer(request: CustomerRequest): Promise<Customer> {
  return apiPost<Customer>(BASE, request)
}

export function updateCustomer(id: number, request: CustomerRequest): Promise<Customer> {
  return apiPut<Customer>(`${BASE}/${String(id)}`, request)
}

/** Soft-delete: also soft-deletes the customer's vehicles and disables the login. Deleting twice is harmless (204). */
export function deleteCustomer(id: number): Promise<void> {
  return apiDelete(`${BASE}/${String(id)}`)
}

/** `service/dto/WorkOrderVehicleSummary`: the vehicle as an order shows it, also when the vehicle was soft-deleted. */
export interface VisitVehicle {
  id: number
  make: string
  model: string
  modelYear: number | null
  vin: string
  licensePlate: string
  deleted: boolean
}

/**
 * The members shared by `StaffWorkOrderResponse` and `CustomerWorkOrderResponse` that the visit timeline shows. The
 * staff variant has more (advisor, mechanic, notes); they are not needed here, so they are not typed.
 */
export interface Visit {
  id: number
  status: WorkOrderStatus
  complaint: string
  intakeDate: string
  vehicle: VisitVehicle
  /** The server's total (a JSON number with at most two decimals); shown as is, never recomputed. */
  total: number
}

/**
 * `GET /api/customers/{id}/work-orders`: the orders placed under the customer, also after the customer or a vehicle was
 * soft-deleted. The server sorts newest intake first by default; the card asks for it explicitly.
 */
export function listCustomerVisits(
  customerId: number,
  query: PageQuery,
  signal?: AbortSignal,
): Promise<PageResponse<Visit>> {
  return apiGet<PageResponse<Visit>>(
    `${BASE}/${String(customerId)}/work-orders`,
    { page: query.page, size: query.size, sort: query.sort },
    signal,
  )
}

/** `service/dto/CustomerAccountRequest`: same username and password rules as an employee login. */
export interface CustomerAccountRequest {
  username: string
  password: string
}

/**
 * `POST /api/customers/{id}/account` (201). 409 when the customer already has a login, the username is taken, or the
 * customer was deleted.
 */
export function createCustomerAccount(customerId: number, request: CustomerAccountRequest): Promise<CustomerAccount> {
  return apiPost<CustomerAccount>(`${BASE}/${String(customerId)}/account`, request)
}

/** `PUT /api/customers/{id}/account`; enabling the login of a deleted customer is 409, disabling it is allowed. */
export function setCustomerAccountEnabled(customerId: number, enabled: boolean): Promise<CustomerAccount> {
  return apiPut<CustomerAccount>(`${BASE}/${String(customerId)}/account`, { enabled })
}
