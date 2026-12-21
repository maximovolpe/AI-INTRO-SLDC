import { localInstant, parseDay, rangeError } from '../workorders/workOrderListParams'
import type { AuditLogApiFilter } from './auditApi'

/**
 * The audit log filters as the address holds them (`?entityType=WORK_ORDER&entityId=31&actor=admin&from=2026-12-01&
 * to=2026-12-05&page=2`) and as the form edits them. Pure functions, no React. The checks mirror `AuditLogController`:
 * entity type `[A-Za-z][A-Za-z0-9_]{0,49}`, a positive entity id, an actor of 1 to 100 characters, From not after To.
 */
export interface AuditFilterValues {
  entityType: string | null
  entityId: number | null
  actor: string | null
  /** Calendar days, `YYYY-MM-DD`. */
  from: string | null
  to: string | null
}

export interface AuditListState {
  filters: AuditFilterValues
  /** 1-based. */
  page: number
}

export const NO_AUDIT_FILTERS: AuditFilterValues = { entityType: null, entityId: null, actor: null, from: null, to: null }

const ENTITY_TYPE_PATTERN = /^[A-Za-z][A-Za-z0-9_]{0,49}$/
const ENTITY_ID_PATTERN = /^[1-9]\d{0,15}$/
export const ACTOR_MAX = 100

function parseEntityId(raw: string | null): number | null {
  if (raw === null || !ENTITY_ID_PATTERN.test(raw)) return null
  const value = Number(raw)
  return Number.isSafeInteger(value) ? value : null
}

function parsePage(raw: string | null): number {
  if (raw === null || !/^\d{1,9}$/.test(raw)) return 1
  const value = Number(raw)
  return value >= 1 ? value : 1
}

/** Reads the address; a value the server would refuse is ignored rather than sent. */
export function parseAuditParams(params: URLSearchParams): AuditListState {
  const entityType = params.get('entityType')
  const actor = params.get('actor')
  return {
    filters: {
      entityType: entityType !== null && ENTITY_TYPE_PATTERN.test(entityType) ? entityType.toUpperCase() : null,
      entityId: parseEntityId(params.get('entityId')),
      actor: actor !== null && actor.length >= 1 && actor.length <= ACTOR_MAX ? actor : null,
      from: parseDay(params.get('from')),
      to: parseDay(params.get('to')),
    },
    page: parsePage(params.get('page')),
  }
}

/** The address of a state; empty filters and the first page are left out. */
export function toAuditParams(state: AuditListState): Record<string, string> {
  const params: Record<string, string> = {}
  const { entityType, entityId, actor, from, to } = state.filters
  if (entityType !== null) params.entityType = entityType
  if (entityId !== null) params.entityId = String(entityId)
  if (actor !== null) params.actor = actor
  if (from !== null) params.from = from
  if (to !== null) params.to = to
  if (state.page > 1) params.page = String(state.page)
  return params
}

/** The server filters on instants, both bounds inclusive: From starts at local midnight, To ends at its last millisecond. */
export function toAuditApiFilter(filters: AuditFilterValues): AuditLogApiFilter {
  return {
    entityType: filters.entityType ?? undefined,
    entityId: filters.entityId ?? undefined,
    actor: filters.actor ?? undefined,
    from: filters.from === null ? undefined : localInstant(filters.from, false),
    to: filters.to === null ? undefined : localInstant(filters.to, true),
  }
}

export function hasAuditFilters(filters: AuditFilterValues): boolean {
  return Object.values(filters).some((value) => value !== null)
}

/** The form's text values. */
export interface AuditFilterForm {
  entityType: string
  entityId: string
  actor: string
  from: string
  to: string
}

export type AuditFilterErrors = Partial<Record<keyof AuditFilterForm, string>>

export function formFrom(filters: AuditFilterValues): AuditFilterForm {
  return {
    entityType: filters.entityType ?? '',
    entityId: filters.entityId === null ? '' : String(filters.entityId),
    actor: filters.actor ?? '',
    from: filters.from ?? '',
    to: filters.to ?? '',
  }
}

/** Checks the form; returns the errors, or the filters to apply when there are none. */
export function readAuditForm(form: AuditFilterForm): { errors: AuditFilterErrors } | { filters: AuditFilterValues } {
  const errors: AuditFilterErrors = {}
  const entityType = form.entityType.trim()
  const entityId = form.entityId.trim()
  const actor = form.actor.trim()
  if (entityType !== '' && !ENTITY_TYPE_PATTERN.test(entityType)) {
    errors.entityType = 'Use letters, digits and underscores, starting with a letter (at most 50), for example WORK_ORDER.'
  }
  if (entityId !== '' && parseEntityId(entityId) === null) errors.entityId = 'Enter a whole number of 1 or more.'
  if (actor.length > ACTOR_MAX) errors.actor = `At most ${String(ACTOR_MAX)} characters.`
  const from = form.from === '' ? null : parseDay(form.from)
  const to = form.to === '' ? null : parseDay(form.to)
  if (form.from !== '' && from === null) errors.from = 'Enter a valid date.'
  if (form.to !== '' && to === null) errors.to = 'Enter a valid date.'
  const range = rangeError({ from, to })
  if (range !== null) {
    errors.from = range
    errors.to = range
  }
  if (Object.keys(errors).length > 0) return { errors }
  return {
    filters: {
      entityType: entityType === '' ? null : entityType.toUpperCase(),
      entityId: entityId === '' ? null : parseEntityId(entityId),
      actor: actor === '' ? null : actor,
      from,
      to,
    },
  }
}
