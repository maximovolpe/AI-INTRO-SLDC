import { apiGet } from '../../api/client'
import type { PageQuery, PageResponse } from '../../api/types'

/** `service/audit/AuditAction`; the names are stored in the log, so the list only ever grows. */
export const AUDIT_ACTIONS = [
  'STATUS_CHANGE',
  'STATUS_CANCEL',
  'STATUS_ROLLBACK',
  'TOTAL_CHANGE',
  'PAYMENT_RECORDED',
  'PAYMENT_UPDATED',
  'PAYMENT_DELETED',
] as const

export type AuditAction = (typeof AUDIT_ACTIONS)[number]

/**
 * `service/dto/AuditLogEntryResponse`. `action` is typed as a plain string because an entry written by a newer server
 * may carry an action this client does not know yet; it is then shown as stored.
 */
export interface AuditLogEntry {
  id: number
  actorUsername: string
  actorAccountId: number | null
  occurredAt: string
  entityType: string
  entityId: number
  action: string
  oldValue: string | null
  newValue: string | null
  reason: string | null
}

/**
 * The filters of `GET /api/audit-log` in their wire format: `entityType` matched ignoring case, `actor` exactly, `from`
 * and `to` ISO-8601 instants (both inclusive). A missing member means "no filter".
 */
export interface AuditLogApiFilter {
  entityType?: string
  entityId?: number
  actor?: string
  from?: string
  to?: string
}

/** ADMIN only; newest first unless `sort` says otherwise. */
export function listAuditLog(
  filter: AuditLogApiFilter,
  query: PageQuery,
  signal?: AbortSignal,
): Promise<PageResponse<AuditLogEntry>> {
  return apiGet<PageResponse<AuditLogEntry>>(
    '/api/audit-log',
    {
      entityType: filter.entityType,
      entityId: filter.entityId,
      actor: filter.actor,
      from: filter.from,
      to: filter.to,
      page: query.page,
      size: query.size,
      sort: query.sort,
    },
    signal,
  )
}
