import { WORK_ORDER_STATUSES, type WorkOrderStatus } from '../../api/types'
import { WORK_ORDER_SORT_FIELDS, type WorkOrderApiFilter, type WorkOrderSortField } from './workOrdersApi'

/**
 * The state of the work order table as it lives in the address, so a reload or a shared link shows the same list:
 * `?status=READY&from=2026-12-01&to=2026-12-05&mechanicId=2&vehicleId=4&page=2&sort=total,asc`. Dates are calendar
 * days in the user's time zone; the page is 1-based. Values that cannot be read are ignored, like a missing one.
 */
export interface WorkOrderFilterValues {
  status: WorkOrderStatus | null
  /** `YYYY-MM-DD`, the first day included. */
  from: string | null
  /** `YYYY-MM-DD`, the last day included. */
  to: string | null
  mechanicId: number | null
  vehicleId: number | null
}

export type SortDirection = 'asc' | 'desc'

export interface WorkOrderSort {
  field: WorkOrderSortField
  direction: SortDirection
}

export interface WorkOrderListState {
  filters: WorkOrderFilterValues
  /** 1-based, as shown. */
  page: number
  sort: WorkOrderSort
}

export const NO_FILTERS: WorkOrderFilterValues = { status: null, from: null, to: null, mechanicId: null, vehicleId: null }

/** Newest intake first, as the server does by default; always sent explicitly. */
export const DEFAULT_SORT: WorkOrderSort = { field: 'intakeDate', direction: 'desc' }

export const RANGE_ERROR = 'The From date must be on or before the To date.'

const DATE_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/

/** A real calendar day in `YYYY-MM-DD` form (rejects `2026-02-30`), or `null`. */
export function parseDay(raw: string | null): string | null {
  if (raw === null) return null
  const match = DATE_PATTERN.exec(raw)
  if (match === null) return null
  const [, year, month, day] = match.map(Number) as [number, number, number, number]
  const date = new Date(year, month - 1, day)
  const valid = date.getFullYear() === year && date.getMonth() === month - 1 && date.getDate() === day
  return valid ? raw : null
}

function parsePositiveId(raw: string | null): number | null {
  if (raw === null || !/^[1-9]\d{0,15}$/.test(raw)) return null
  const value = Number(raw)
  return Number.isSafeInteger(value) ? value : null
}

function parseStatus(raw: string | null): WorkOrderStatus | null {
  return WORK_ORDER_STATUSES.find((status) => status === raw) ?? null
}

function parsePage(raw: string | null): number {
  if (raw === null || !/^\d{1,9}$/.test(raw)) return 1
  const value = Number(raw)
  return value >= 1 ? value : 1
}

function parseSort(raw: string | null): WorkOrderSort {
  if (raw === null) return DEFAULT_SORT
  const [field, direction, ...rest] = raw.split(',')
  const knownField = WORK_ORDER_SORT_FIELDS.find((candidate) => candidate === field)
  if (knownField === undefined || rest.length > 0 || (direction !== 'asc' && direction !== 'desc')) return DEFAULT_SORT
  return { field: knownField, direction }
}

export function parseListParams(params: URLSearchParams): WorkOrderListState {
  return {
    filters: {
      status: parseStatus(params.get('status')),
      from: parseDay(params.get('from')),
      to: parseDay(params.get('to')),
      mechanicId: parsePositiveId(params.get('mechanicId')),
      vehicleId: parsePositiveId(params.get('vehicleId')),
    },
    page: parsePage(params.get('page')),
    sort: parseSort(params.get('sort')),
  }
}

export function sortParam(sort: WorkOrderSort): string {
  return `${sort.field},${sort.direction}`
}

/** The address form of the state; defaults (no filter, page 1, newest first) are left out to keep links short. */
export function toListParams(state: WorkOrderListState): Record<string, string> {
  const params: Record<string, string> = {}
  const { filters } = state
  if (filters.status !== null) params.status = filters.status
  if (filters.from !== null) params.from = filters.from
  if (filters.to !== null) params.to = filters.to
  if (filters.mechanicId !== null) params.mechanicId = String(filters.mechanicId)
  if (filters.vehicleId !== null) params.vehicleId = String(filters.vehicleId)
  if (state.page > 1) params.page = String(state.page)
  if (state.sort.field !== DEFAULT_SORT.field || state.sort.direction !== DEFAULT_SORT.direction) {
    params.sort = sortParam(state.sort)
  }
  return params
}

/** `YYYY-MM-DD` strings compare like the days they name. */
export function rangeError(filters: Pick<WorkOrderFilterValues, 'from' | 'to'>): string | null {
  return filters.from !== null && filters.to !== null && filters.from > filters.to ? RANGE_ERROR : null
}

/** A calendar day as a UTC instant: its local midnight, or its last millisecond when `endOfDay`. */
export function localInstant(day: string, endOfDay: boolean): string {
  const [year, month, date] = day.split('-').map(Number) as [number, number, number]
  const instant = endOfDay ? new Date(year, month - 1, date, 23, 59, 59, 999) : new Date(year, month - 1, date)
  return instant.toISOString()
}

/**
 * The server filters on intake instants, both bounds inclusive: the From day starts at local midnight and the To day
 * ends at its last millisecond, each converted to UTC.
 */
export function toApiFilter(filters: WorkOrderFilterValues): WorkOrderApiFilter {
  return {
    status: filters.status ?? undefined,
    from: filters.from === null ? undefined : localInstant(filters.from, false),
    to: filters.to === null ? undefined : localInstant(filters.to, true),
    mechanicId: filters.mechanicId ?? undefined,
    vehicleId: filters.vehicleId ?? undefined,
  }
}

export function hasFilters(filters: WorkOrderFilterValues): boolean {
  return Object.values(filters).some((value) => value !== null)
}
