import type { Employee } from './employeesApi'

/** An active mechanic without a login as `GET /api/employees` returns it; override any member per test. */
export function anEmployee(overrides: Partial<Employee> = {}): Employee {
  const id = overrides.id ?? 2
  return {
    id,
    fullName: `Employee ${String(id)}`,
    role: 'MECHANIC',
    hourlyRate: 35,
    specialization: null,
    active: true,
    account: null,
    ...overrides,
  }
}
