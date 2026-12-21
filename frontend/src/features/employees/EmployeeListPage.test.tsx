import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import { anEmployee } from './employeeTestData'
import type { Employee } from './employeesApi'
import { EMPLOYEE_PAGE_SIZE } from './EmployeeListPage'

/** Serves `employees` like the backend (paged, `role` and `active` filters) and records list and account calls. */
function serveEmployees(employees: Employee[]) {
  const store = {
    rows: [...employees],
    listRequests: [] as URLSearchParams[],
    accountPuts: [] as { id: number; body: unknown }[],
  }
  server.use(
    http.get('/api/employees', ({ request }) => {
      const params = new URL(request.url).searchParams
      store.listRequests.push(params)
      const page = Number(params.get('page') ?? '0')
      const size = Number(params.get('size') ?? '20')
      const role = params.get('role')
      const active = params.get('active')
      const rows = store.rows.filter(
        (row) => (role === null || row.role === role) && (active === null || String(row.active) === active),
      )
      return HttpResponse.json(pageOf(rows.slice(page * size, page * size + size), page, size, rows.length))
    }),
    http.put('/api/employees/:id/account', async ({ params, request }) => {
      const id = Number(params.id)
      const body = (await request.json()) as { enabled: boolean }
      store.accountPuts.push({ id, body })
      const employee = store.rows.find((row) => row.id === id)
      if (employee === undefined || employee.account === null) return new HttpResponse(null, { status: 404 })
      const account = { ...employee.account, enabled: body.enabled }
      store.rows = store.rows.map((row) => (row.id === id ? { ...row, account } : row))
      return HttpResponse.json(account)
    }),
  )
  return store
}

function rowOf(name: string): HTMLElement {
  const row = screen.getByRole('cell', { name }).closest('tr')
  if (row === null) throw new Error(`No row for ${name}`)
  return row
}

describe('EmployeeListPage', () => {
  it('lists employees with their login and requests the right page', async () => {
    const employees = Array.from({ length: EMPLOYEE_PAGE_SIZE + 1 }, (_, index) => anEmployee({ id: index + 1 }))
    employees[0] = anEmployee({
      id: 1,
      fullName: 'Mike Brown',
      hourlyRate: 42.5,
      specialization: 'Brakes',
      account: { id: 5, username: 'mike', role: 'MECHANIC', enabled: true },
    })
    const store = serveEmployees(employees)
    signInAs('admin')
    const { user, currentUrl } = renderApp('/employees')

    await screen.findByRole('cell', { name: 'Mike Brown' })
    const row = rowOf('Mike Brown')
    expect(within(row).getByText('Mechanic')).toBeInTheDocument()
    expect(within(row).getByText('42.50')).toBeInTheDocument()
    expect(within(row).getByText('Brakes')).toBeInTheDocument()
    expect(within(row).getByText('mike')).toBeInTheDocument()
    expect(within(row).getByRole('link', { name: 'Edit Mike Brown' })).toHaveAttribute('href', '/employees/1/edit')
    expect(within(rowOf('Employee 2')).getByText('None')).toBeInTheDocument()
    expect(within(rowOf('Employee 2')).queryByRole('button')).not.toBeInTheDocument()
    expect(Object.fromEntries(store.listRequests[0] ?? [])).toEqual({ page: '0', size: String(EMPLOYEE_PAGE_SIZE) })

    await user.click(screen.getByRole('button', { name: 'Next' }))

    expect(await screen.findByRole('cell', { name: 'Employee 21' })).toBeInTheDocument()
    expect(store.listRequests.at(-1)?.get('page')).toBe('1')
    expect(currentUrl()).toBe('/employees?page=2')
  })

  it('filters by role and active state and keeps the filters in the address', async () => {
    const store = serveEmployees([
      anEmployee({ id: 1, fullName: 'Ada Admin', role: 'ADMIN' }),
      anEmployee({ id: 2, fullName: 'Mike Brown' }),
      anEmployee({ id: 3, fullName: 'Old Mechanic', active: false }),
    ])
    signInAs('admin')
    const { user, currentUrl } = renderApp('/employees')

    await screen.findByRole('cell', { name: 'Ada Admin' })
    await user.selectOptions(screen.getByLabelText('Role'), 'Mechanic')
    expect(await screen.findByText('Page 1 of 1 (2 employees)')).toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText('State'), 'Inactive')

    expect(await screen.findByText('Page 1 of 1 (1 employee)')).toBeInTheDocument()
    expect(screen.getByRole('cell', { name: 'Old Mechanic' })).toBeInTheDocument()
    expect(Object.fromEntries(store.listRequests.at(-1) ?? [])).toEqual({
      role: 'MECHANIC',
      active: 'false',
      page: '0',
      size: String(EMPLOYEE_PAGE_SIZE),
    })
    expect(currentUrl()).toBe('/employees?role=MECHANIC&active=false')

    await user.selectOptions(screen.getByLabelText('Role'), 'Administrator')
    expect(await screen.findByText('No employees match these filters.')).toBeInTheDocument()
  })

  it('disables a login with PUT .../account {enabled:false} and enables it again', async () => {
    const store = serveEmployees([
      anEmployee({ id: 2, fullName: 'Mike Brown', account: { id: 5, username: 'mike', role: 'MECHANIC', enabled: true } }),
    ])
    signInAs('admin')
    const { user } = renderApp('/employees')

    await screen.findByRole('cell', { name: 'Mike Brown' })
    await user.click(screen.getByRole('button', { name: 'Disable login of Mike Brown' }))

    expect(await screen.findByText('Login mike of Mike Brown was disabled.')).toBeInTheDocument()
    expect(store.accountPuts).toEqual([{ id: 2, body: { enabled: false } }])
    expect(await screen.findByText('mike (disabled)')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Enable login of Mike Brown' }))

    expect(await screen.findByText('Login mike of Mike Brown was enabled.')).toBeInTheDocument()
    expect(store.accountPuts.at(-1)).toEqual({ id: 2, body: { enabled: true } })
  })

  it('shows the conflict when the last administrator login would be disabled', async () => {
    serveEmployees([
      anEmployee({ id: 1, fullName: 'Ada Admin', role: 'ADMIN', account: { id: 1, username: 'admin', role: 'ADMIN', enabled: true } }),
    ])
    server.use(
      http.put('/api/employees/1/account', () =>
        problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'The last enabled administrator login cannot be removed.',
        }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/employees')

    await screen.findByRole('cell', { name: 'Ada Admin' })
    await user.click(screen.getByRole('button', { name: 'Disable login of Ada Admin' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('The last enabled administrator login cannot be removed.')
    expect(within(rowOf('Ada Admin')).getByText('admin')).toBeInTheDocument()
  })

  it('shows a failed load and loads again on request', async () => {
    let fail = true
    server.use(
      http.get('/api/employees', () =>
        fail
          ? problem(500, { type: 'urn:car-repair:problem:internal-error', title: 'Internal error', detail: 'Boom.' })
          : HttpResponse.json(pageOf([], 0, EMPLOYEE_PAGE_SIZE, 0)),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/employees')

    expect(await screen.findByRole('alert')).toHaveTextContent('Boom.')
    fail = false
    await user.click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByText('No employees found.')).toBeInTheDocument()
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', (role) => {
    signInAs(role)
    renderApp('/employees')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Employees' })).not.toBeInTheDocument()
  })
})
