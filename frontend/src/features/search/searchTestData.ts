import { http, HttpResponse } from 'msw'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import type { SearchCustomerResult, SearchResponse, SearchVehicleResult } from './searchApi'

export function aSearchCustomer(overrides: Partial<SearchCustomerResult> = {}): SearchCustomerResult {
  const id = overrides.id ?? 1
  return { id, fullName: `Customer ${String(id)}`, phone: `+4930000000${String(id)}`, email: null, ...overrides }
}

export function aSearchVehicle(overrides: Partial<SearchVehicleResult> = {}): SearchVehicleResult {
  const id = overrides.id ?? 4
  return {
    id,
    customerId: 1,
    ownerName: 'Ann Smith',
    make: 'Toyota',
    model: 'Corolla',
    modelYear: 2018,
    vin: `JTDBR32E30000${String(id).padStart(4, '0')}`,
    licensePlate: `ABC ${String(id).padStart(3, '0')}`,
    ...overrides,
  }
}

/** The query of one recorded `GET /api/search` request. */
export interface SearchCall {
  q: string | null
  page: string | null
  size: string | null
}

/**
 * Answers `GET /api/search` with `respond(call)` and records every call. The default answer has no results; `respond`
 * gets the parsed query, so a test can answer per page.
 */
export function serveSearch(
  respond: (call: SearchCall) => SearchResponse = () => ({
    customers: pageOf([], 0, 10, 0),
    vehicles: pageOf([], 0, 10, 0),
  }),
): SearchCall[] {
  const calls: SearchCall[] = []
  server.use(
    http.get('/api/search', ({ request }) => {
      const params = new URL(request.url).searchParams
      const call = { q: params.get('q'), page: params.get('page'), size: params.get('size') }
      calls.push(call)
      return HttpResponse.json(respond(call))
    }),
  )
  return calls
}
