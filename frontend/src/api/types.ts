/** Hand-written mirrors of the backend DTOs shared by several features. */

export const ROLES = ['ADMIN', 'MECHANIC', 'CUSTOMER'] as const

export type Role = (typeof ROLES)[number]

export function isRole(value: unknown): value is Role {
  return typeof value === 'string' && (ROLES as readonly string[]).includes(value)
}

/** `service/dto/PageResponse`: `page` is zero-based; `size` is the size the server used (it caps at 100). */
export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

/** Paging query of every list endpoint; `sort` is `field` or `field,asc|desc`. */
export interface PageQuery {
  page?: number
  size?: number
  sort?: string
}

/** `domain/workorder/WorkOrderStatus`, in lifecycle order. */
export const WORK_ORDER_STATUSES = [
  'APPOINTMENT',
  'WORK_ORDER',
  'IN_PROGRESS',
  'ON_HOLD',
  'READY',
  'PAID',
  'CLOSED',
  'CANCELLED',
] as const

export type WorkOrderStatus = (typeof WORK_ORDER_STATUSES)[number]
