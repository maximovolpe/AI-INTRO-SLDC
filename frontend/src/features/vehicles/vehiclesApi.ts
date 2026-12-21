import { ApiError } from '../../api/errors'
import { apiGet, apiPost, apiPut, apiRequest } from '../../api/client'
import type { PageQuery, PageResponse, WorkOrderStatus } from '../../api/types'
import { search, type SearchCustomerResult } from '../search/searchApi'

/**
 * `service/dto/VehicleResponse`. Lists hold live vehicles only; `GET /api/vehicles/{id}` also returns a soft-deleted
 * vehicle to an ADMIN (`deleted` true).
 */
export interface Vehicle {
  id: number
  /** The owner now; a different value in an update transfers the vehicle. */
  customerId: number
  make: string
  model: string
  modelYear: number | null
  /** Stored trimmed and upper-case. */
  vin: string
  licensePlate: string
  mileage: number
  color: string | null
  deleted: boolean
  deletedAt: string | null
}

/** `service/dto/VehicleRequest`: the body of create and of the full-replacement update. */
export interface VehicleRequest {
  customerId: number
  make: string
  model: string
  modelYear: number | null
  vin: string
  licensePlate: string
  mileage: number
  /** `null` (or blank) means no colour. */
  color: string | null
}

/** Server limits from `VehicleRequest`, `@Vin`, `@ModelYear` and the storage, repeated for client-side convenience checks. */
export const VEHICLE_LIMITS = {
  make: 100,
  model: 100,
  vin: 32,
  licensePlate: 32,
  color: 50,
  firstModelYear: 1900,
  /** Java `int`, the type of the mileage column. */
  maxMileage: 2_147_483_647,
} as const

/** `app.storage.max-file-size` and `spring.servlet.multipart.max-file-size` (5MB, binary megabytes as Spring counts). */
export const PHOTO_MAX_BYTES = 5 * 1024 * 1024

/** The formats the server recognises from the bytes; the browser's type is only a first, friendlier check. */
export const PHOTO_TYPES = ['image/png', 'image/jpeg', 'image/webp'] as const

/** `service/dto/WorkOrderCustomerSummary`: the customer an order was placed under, also after a transfer or a delete. */
export interface OrderCustomer {
  id: number
  fullName: string
  deleted: boolean
}

/**
 * An item of `GET /api/vehicles/{id}/work-orders` as an ADMIN gets it (`StaffWorkOrderResponse`). Only the members the
 * vehicle card shows are typed.
 */
export interface VehicleOrder {
  id: number
  status: WorkOrderStatus
  complaint: string
  intakeDate: string
  customer: OrderCustomer
  /** The server's total; shown as is, never recomputed. */
  total: number
}

/** A live customer found by `GET /api/search` (`service/dto/SearchCustomerResult`). */
export type OwnerCandidate = SearchCustomerResult

const BASE = '/api/vehicles'

function vehiclePath(id: number): string {
  return `${BASE}/${String(id)}`
}

/** Live vehicles, optionally only those `customerId` owns now. The server caps `size` at 100. */
export function listVehicles(
  filter: { customerId?: number },
  query: PageQuery,
  signal?: AbortSignal,
): Promise<PageResponse<Vehicle>> {
  return apiGet<PageResponse<Vehicle>>(
    BASE,
    { customerId: filter.customerId, page: query.page, size: query.size, sort: query.sort },
    signal,
  )
}

export function getVehicle(id: number, signal?: AbortSignal): Promise<Vehicle> {
  return apiGet<Vehicle>(vehiclePath(id), undefined, signal)
}

export function createVehicle(request: VehicleRequest): Promise<Vehicle> {
  return apiPost<Vehicle>(BASE, request)
}

/** Full replacement; a `customerId` different from the current owner is the ownership transfer. */
export function updateVehicle(id: number, request: VehicleRequest): Promise<Vehicle> {
  return apiPut<Vehicle>(vehiclePath(id), request)
}

/**
 * `GET /api/vehicles/{id}/work-orders`: every order of the vehicle, whoever it was placed under, for an ADMIN. Newest
 * intake first is the server's default; the card asks for it explicitly.
 */
export function listVehicleOrders(
  vehicleId: number,
  query: PageQuery,
  signal?: AbortSignal,
): Promise<PageResponse<VehicleOrder>> {
  return apiGet<PageResponse<VehicleOrder>>(
    `${vehiclePath(vehicleId)}/work-orders`,
    { page: query.page, size: query.size, sort: query.sort },
    signal,
  )
}

/** The photo bytes, or `null` when the vehicle has none (the server answers 404 for that). */
export async function getVehiclePhoto(vehicleId: number, signal?: AbortSignal): Promise<Blob | null> {
  try {
    return await apiRequest<Blob>(`${vehiclePath(vehicleId)}/photo`, { signal, responseType: 'blob' })
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return null
    throw error
  }
}

/** Attaches or replaces the photo: multipart with one part named `file` (204). */
export function uploadVehiclePhoto(vehicleId: number, file: File): Promise<void> {
  const body = new FormData()
  body.append('file', file)
  return apiRequest<undefined>(`${vehiclePath(vehicleId)}/photo`, { method: 'PUT', body })
}

/** How many owner candidates one search shows; a more specific text narrows them. */
export const OWNER_SEARCH_SIZE = 10

/**
 * Live customers whose name contains the text, or whose phone starts with it when it holds a digit (`GET /api/search`,
 * 2 to 100 characters). Only the customer half of the answer is used; the owner selector needs nothing else.
 */
export async function findOwners(text: string, signal?: AbortSignal): Promise<PageResponse<OwnerCandidate>> {
  const result = await search(text, { page: 0, size: OWNER_SEARCH_SIZE }, signal)
  return result.customers
}
