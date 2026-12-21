import { apiGet, apiPost, apiPut } from '../../api/client'
import type { PageQuery, PageResponse, Role } from '../../api/types'
import type { AccountRequest } from '../accounts/accountRules'

/** Employees are staff: the server refuses CUSTOMER (`@StaffRole`). */
export type StaffRole = Extract<Role, 'ADMIN' | 'MECHANIC'>

export const STAFF_ROLES: readonly StaffRole[] = ['MECHANIC', 'ADMIN']

/** `service/dto/EmployeeAccountResponse`: no password hash is ever sent. */
export interface EmployeeAccount {
  id: number
  username: string
  role: StaffRole
  enabled: boolean
}

/** `service/dto/EmployeeResponse`. `hourlyRate` is a JSON number with at most two decimals, shown as is. */
export interface Employee {
  id: number
  fullName: string
  role: StaffRole
  hourlyRate: number
  specialization: string | null
  active: boolean
  account: EmployeeAccount | null
}

/** `service/dto/EmployeeCreateRequest`; `account` is optional (a login can also be created later). */
export interface EmployeeCreateRequest {
  fullName: string
  role: StaffRole
  hourlyRate: number
  specialization: string | null
  account?: AccountRequest
}

/** `service/dto/EmployeeUpdateRequest` (full replacement); `active=false` also disables the login. */
export interface EmployeeUpdateRequest {
  fullName: string
  role: StaffRole
  hourlyRate: number
  specialization: string | null
  active: boolean
}

export interface EmployeeFilter {
  role?: StaffRole
  active?: boolean
}

/** Server limits from the request records, repeated only for client-side convenience checks. */
export const EMPLOYEE_LIMITS = { fullName: 200, specialization: 200 } as const

const BASE = '/api/employees'

/** Sorted by `fullName` unless `sort` says otherwise; `size` is capped at 100 by the server. */
export function listEmployees(
  filter: EmployeeFilter,
  query: PageQuery,
  signal?: AbortSignal,
): Promise<PageResponse<Employee>> {
  return apiGet<PageResponse<Employee>>(
    BASE,
    { role: filter.role, active: filter.active, page: query.page, size: query.size, sort: query.sort },
    signal,
  )
}

export function getEmployee(id: number, signal?: AbortSignal): Promise<Employee> {
  return apiGet<Employee>(`${BASE}/${String(id)}`, undefined, signal)
}

export function createEmployee(request: EmployeeCreateRequest): Promise<Employee> {
  return apiPost<Employee>(BASE, request)
}

export function updateEmployee(id: number, request: EmployeeUpdateRequest): Promise<Employee> {
  return apiPut<Employee>(`${BASE}/${String(id)}`, request)
}

/** `POST /api/employees/{id}/account` (201); 409 for a second login, a taken username or an inactive employee. */
export function createEmployeeAccount(employeeId: number, request: AccountRequest): Promise<EmployeeAccount> {
  return apiPost<EmployeeAccount>(`${BASE}/${String(employeeId)}/account`, request)
}

/** `PUT /api/employees/{id}/account`; disabling the last enabled ADMIN login is 409. */
export function setEmployeeAccountEnabled(employeeId: number, enabled: boolean): Promise<EmployeeAccount> {
  return apiPut<EmployeeAccount>(`${BASE}/${String(employeeId)}/account`, { enabled })
}
