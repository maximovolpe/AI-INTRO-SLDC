import { apiDelete, apiGet, apiPost, apiPut } from '../../api/client'
import type { PageQuery, PageResponse } from '../../api/types'

/**
 * `service/dto/RepairServiceResponse`. Money arrives as a JSON number with at most two decimals and is shown as is.
 * `price` is a flat price per job; `standardHours` is informational and never enters pricing.
 */
export interface RepairService {
  id: number
  code: string
  name: string
  standardHours: number
  price: number
  active: boolean
}

/** `service/dto/RepairServiceCreateRequest`; the update adds `active` (full replacement). */
export interface RepairServiceRequest {
  code: string
  name: string
  standardHours: number
  price: number
}

export type RepairServiceUpdate = RepairServiceRequest & { active: boolean }

/**
 * `service/dto/AdminPartResponse`. These screens are ADMIN only, so the purchase price is always present; a mechanic
 * would receive `MechanicPartResponse` without it.
 */
export interface Part {
  id: number
  sku: string
  name: string
  purchasePrice: number
  salePrice: number
  active: boolean
}

/** `service/dto/PartCreateRequest`; the update adds `active` (full replacement). */
export interface PartRequest {
  sku: string
  name: string
  purchasePrice: number
  salePrice: number
}

export type PartUpdate = PartRequest & { active: boolean }

/** `active` absent lists every entry, retired ones included. */
export interface CatalogFilter {
  active?: boolean
}

/** Server limits of the request records, repeated only for client-side convenience checks. */
export const CATALOG_LIMITS = { code: 50, name: 200 } as const

const SERVICES = '/api/services'
const PARTS = '/api/parts'

function listQuery(filter: CatalogFilter, query: PageQuery) {
  return { active: filter.active, page: query.page, size: query.size, sort: query.sort }
}

export function listServices(
  filter: CatalogFilter,
  query: PageQuery,
  signal?: AbortSignal,
): Promise<PageResponse<RepairService>> {
  return apiGet<PageResponse<RepairService>>(SERVICES, listQuery(filter, query), signal)
}

export function getService(id: number, signal?: AbortSignal): Promise<RepairService> {
  return apiGet<RepairService>(`${SERVICES}/${String(id)}`, undefined, signal)
}

export function createService(request: RepairServiceRequest): Promise<RepairService> {
  return apiPost<RepairService>(SERVICES, request)
}

export function updateService(id: number, request: RepairServiceUpdate): Promise<RepairService> {
  return apiPut<RepairService>(`${SERVICES}/${String(id)}`, request)
}

/** Hard delete; the server answers 409 while a work order line references the service (retire it instead). */
export function deleteService(id: number): Promise<void> {
  return apiDelete(`${SERVICES}/${String(id)}`)
}

export function listParts(filter: CatalogFilter, query: PageQuery, signal?: AbortSignal): Promise<PageResponse<Part>> {
  return apiGet<PageResponse<Part>>(PARTS, listQuery(filter, query), signal)
}

export function getPart(id: number, signal?: AbortSignal): Promise<Part> {
  return apiGet<Part>(`${PARTS}/${String(id)}`, undefined, signal)
}

export function createPart(request: PartRequest): Promise<Part> {
  return apiPost<Part>(PARTS, request)
}

export function updatePart(id: number, request: PartUpdate): Promise<Part> {
  return apiPut<Part>(`${PARTS}/${String(id)}`, request)
}

/** Hard delete; the server answers 409 while a work order line references the part (retire it instead). */
export function deletePart(id: number): Promise<void> {
  return apiDelete(`${PARTS}/${String(id)}`)
}
