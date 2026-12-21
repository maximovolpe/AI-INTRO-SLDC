import { apiGet } from '../../api/client'
import type { PageQuery, PageResponse } from '../../api/types'

/** `service/dto/SearchCustomerResult`: a live customer found by `GET /api/search`. */
export interface SearchCustomerResult {
  id: number
  fullName: string
  phone: string
  email: string | null
}

/** `service/dto/SearchVehicleResult`: a live vehicle found by `GET /api/search`, with its current owner's name. */
export interface SearchVehicleResult {
  id: number
  customerId: number
  ownerName: string
  make: string
  model: string
  modelYear: number | null
  vin: string
  licensePlate: string
}

/** `service/dto/SearchResponse`: both lists use the same `page` and `size`. */
export interface SearchResponse {
  customers: PageResponse<SearchCustomerResult>
  vehicles: PageResponse<SearchVehicleResult>
}

/** The server refuses a text shorter or longer than this after trimming (400 with `errors[0].field = "q"`). */
export const SEARCH_MIN_LENGTH = 2
export const SEARCH_MAX_LENGTH = 100

/** Whether the trimmed text is one the server accepts; checked before any request. */
export function isSearchable(text: string): boolean {
  const trimmed = text.trim()
  return trimmed.length >= SEARCH_MIN_LENGTH && trimmed.length <= SEARCH_MAX_LENGTH
}

/**
 * `GET /api/search` (ADMIN only). Vehicles match by VIN or plate prefix; customers by phone prefix when the text holds a
 * digit, otherwise by a case-insensitive part of the name. Soft-deleted records are never returned.
 */
export function search(text: string, query: PageQuery, signal?: AbortSignal): Promise<SearchResponse> {
  return apiGet<SearchResponse>('/api/search', { q: text.trim(), page: query.page, size: query.size }, signal)
}
