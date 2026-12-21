import { useCallback, useState } from 'react'
import { Link, useLocation, useSearchParams } from 'react-router'
import { ROLE_LABELS } from '../../layout/navigation'
import { Pagination } from '../../layout/Pagination'
import { errorMessage, pageNumberFrom, usePagedList } from '../../layout/usePagedList'
import { activeFilterFrom, formatAmount, noticeFrom } from '../catalog/catalogSupport'
import {
  listEmployees,
  setEmployeeAccountEnabled,
  STAFF_ROLES,
  type Employee,
  type EmployeeFilter,
  type StaffRole,
} from './employeesApi'
import { TableScroll } from '../../layout/TableScroll'

export const EMPLOYEE_PAGE_SIZE = 20

function roleFilterFrom(params: URLSearchParams): StaffRole | undefined {
  const raw = params.get('role')
  return STAFF_ROLES.find((role) => role === raw)
}

/**
 * ADMIN list of employees, paged by the server and filterable by role and active state (both kept in the address with
 * the page). A login can be enabled or disabled from its row; the server refuses to disable the last ADMIN login (409).
 */
export function EmployeeListPage() {
  const location = useLocation()
  const [searchParams, setSearchParams] = useSearchParams()
  const pageNumber = pageNumberFrom(searchParams)
  const role = roleFilterFrom(searchParams)
  const active = activeFilterFrom(searchParams)
  const [busy, setBusy] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(() => noticeFrom(location.state))

  const loader = useCallback(
    (signal: AbortSignal) => listEmployees({ role, active }, { page: pageNumber - 1, size: EMPLOYEE_PAGE_SIZE }, signal),
    [role, active, pageNumber],
  )
  const { page, loading, error, reload } = usePagedList(loader, 'Loading the employees failed. Please try again.')

  function updateAddress(nextPage: number, filter: EmployeeFilter) {
    const params: Record<string, string> = {}
    if (filter.role !== undefined) params.role = filter.role
    if (filter.active !== undefined) params.active = String(filter.active)
    if (nextPage > 1) params.page = String(nextPage)
    setSearchParams(params)
  }

  async function toggleLogin(employee: Employee) {
    if (employee.account === null) return
    setBusy(true)
    setActionError(null)
    setNotice(null)
    try {
      const updated = await setEmployeeAccountEnabled(employee.id, !employee.account.enabled)
      setNotice(`Login ${updated.username} of ${employee.fullName} was ${updated.enabled ? 'enabled' : 'disabled'}.`)
      reload()
    } catch (failure) {
      setActionError(errorMessage(failure))
    } finally {
      setBusy(false)
    }
  }

  const filtered = role !== undefined || active !== undefined

  return (
    <section aria-labelledby="employees-title" className="page">
      <div className="page-header">
        <h1 id="employees-title">Employees</h1>
        <Link to="/employees/new" className="button-link">
          New employee
        </Link>
      </div>

      <div className="filter-bar">
        <div className="form-field">
          <label htmlFor="employee-filter-role">Role</label>
          <select
            id="employee-filter-role"
            value={role ?? 'all'}
            onChange={(event) => {
              const value = event.target.value
              updateAddress(1, { role: STAFF_ROLES.find((candidate) => candidate === value), active })
            }}
          >
            <option value="all">Any</option>
            {STAFF_ROLES.map((candidate) => (
              <option key={candidate} value={candidate}>
                {ROLE_LABELS[candidate]}
              </option>
            ))}
          </select>
        </div>
        <div className="form-field">
          <label htmlFor="employee-filter-active">State</label>
          <select
            id="employee-filter-active"
            value={active === undefined ? 'all' : String(active)}
            onChange={(event) => {
              const value = event.target.value
              updateAddress(1, { role, active: value === 'all' ? undefined : value === 'true' })
            }}
          >
            <option value="all">Any</option>
            <option value="true">Active</option>
            <option value="false">Inactive</option>
          </select>
        </div>
      </div>

      {notice !== null && (
        <p role="status" className="notice">
          {notice}
        </p>
      )}
      {actionError !== null && (
        <p role="alert" className="form-error">
          {actionError}
        </p>
      )}

      {loading && <p role="status">Loading employees...</p>}
      {error !== null && (
        <div role="alert" className="form-error">
          <p>{error}</p>
          <button type="button" onClick={reload}>
            Try again
          </button>
        </div>
      )}

      {page !== null && !loading && page.content.length === 0 && (
        <p>{filtered ? 'No employees match these filters.' : 'No employees found.'}</p>
      )}

      {page !== null && page.content.length > 0 && (
        <TableScroll>
          <table className="data-table" aria-labelledby="employees-title">
            <thead>
              <tr>
                <th scope="col">Name</th>
                <th scope="col">Role</th>
                <th scope="col" className="numeric">
                  Hourly rate
                </th>
                <th scope="col">Specialization</th>
                <th scope="col">State</th>
                <th scope="col">Login</th>
                <th scope="col">Actions</th>
              </tr>
            </thead>
            <tbody>
              {page.content.map((employee) => (
                <tr key={employee.id}>
                  <td>{employee.fullName}</td>
                  <td>{ROLE_LABELS[employee.role]}</td>
                  <td className="numeric">{formatAmount(employee.hourlyRate)}</td>
                  <td>{employee.specialization ?? '-'}</td>
                  <td>{employee.active ? 'Active' : 'Inactive'}</td>
                  <td>
                    {employee.account === null
                      ? 'None'
                      : `${employee.account.username}${employee.account.enabled ? '' : ' (disabled)'}`}
                  </td>
                  <td className="row-actions">
                    <Link to={`/employees/${String(employee.id)}/edit`} aria-label={`Edit ${employee.fullName}`}>
                      Edit
                    </Link>
                    {employee.account !== null && (employee.account.enabled || employee.active) && (
                      <button
                        type="button"
                        disabled={busy}
                        aria-label={`${employee.account.enabled ? 'Disable' : 'Enable'} login of ${employee.fullName}`}
                        onClick={() => {
                          void toggleLogin(employee)
                        }}
                      >
                        {employee.account.enabled ? 'Disable login' : 'Enable login'}
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </TableScroll>
      )}

      {page !== null && (
        <Pagination
          pageNumber={pageNumber}
          page={page}
          loading={loading}
          noun={{ one: 'employee', many: 'employees' }}
          onPage={(target) => {
            updateAddress(target, { role, active })
          }}
        />
      )}
    </section>
  )
}
