import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import { aMechanic, aWorkOrderDetail, serveNoWorkflow } from '../workorders/workOrderTestData'
import type { AuditLogEntry } from './auditApi'

function anEntry(overrides: Partial<AuditLogEntry> = {}): AuditLogEntry {
  const id = overrides.id ?? 1
  return {
    id,
    actorUsername: 'admin',
    actorAccountId: 1,
    occurredAt: '2026-12-01T10:00:00Z',
    entityType: 'WORK_ORDER',
    entityId: 31,
    action: 'STATUS_CHANGE',
    oldValue: 'WORK_ORDER',
    newValue: 'IN_PROGRESS',
    reason: null,
    ...overrides,
  }
}

function startOf(day: string): string {
  const [year, month, date] = day.split('-').map(Number) as [number, number, number]
  return new Date(year, month - 1, date).toISOString()
}

function endOf(day: string): string {
  const [year, month, date] = day.split('-').map(Number) as [number, number, number]
  return new Date(year, month - 1, date, 23, 59, 59, 999).toISOString()
}

/** Serves the log; `entries` is everything the server holds, paged by the handler. Records each query. */
function serveLog(entries: AuditLogEntry[]): string[] {
  const queries: string[] = []
  server.use(
    http.get('/api/audit-log', ({ request }) => {
      const url = new URL(request.url)
      queries.push(url.search)
      const page = Number(url.searchParams.get('page'))
      const size = Number(url.searchParams.get('size'))
      return HttpResponse.json(pageOf(entries.slice(page * size, page * size + size), page, size, entries.length))
    }),
  )
  return queries
}

function rows(): (string | null)[][] {
  return within(screen.getByRole('table', { name: 'Audit log' }))
    .getAllByRole('row')
    .slice(1)
    .map((row) => within(row).getAllByRole('cell').map((cell) => cell.textContent))
}

describe('AuditLogPage', () => {
  it('lists the entries newest first as the server orders them, with every field', async () => {
    const queries = serveLog([
      anEntry({ id: 3, occurredAt: '2026-12-03T10:00:00Z', action: 'PAYMENT_DELETED', oldValue: 'payment=5 amount=100.00', newValue: null, reason: 'Refunded in cash' }),
      anEntry({ id: 2, occurredAt: '2026-12-02T10:00:00Z', action: 'STATUS_CANCEL', oldValue: 'WORK_ORDER', newValue: 'CANCELLED', reason: 'Customer withdrew', actorUsername: 'ada' }),
      anEntry({ id: 1, entityType: 'CUSTOMER', entityId: 7, action: 'SOMETHING_NEW' }),
    ])
    signInAs('admin')
    renderApp('/audit-log')

    expect(await screen.findByRole('heading', { name: 'Audit log' })).toBeInTheDocument()
    await screen.findByRole('table', { name: 'Audit log' })
    expect(rows().map((cells) => cells.slice(1))).toEqual([
      ['admin', 'WORK_ORDER #31', 'Payment deleted', 'payment=5 amount=100.00', '-', 'Refunded in cash'],
      ['ada', 'WORK_ORDER #31', 'Cancellation', 'WORK_ORDER', 'CANCELLED', 'Customer withdrew'],
      ['admin', 'CUSTOMER #7', 'SOMETHING_NEW', 'WORK_ORDER', 'IN_PROGRESS', '-'],
    ])
    const times = screen.getAllByRole('table')[0]?.querySelectorAll('time') ?? []
    expect(Array.from(times, (time) => time.getAttribute('dateTime'))).toEqual([
      '2026-12-03T10:00:00Z',
      '2026-12-02T10:00:00Z',
      '2026-12-01T10:00:00Z',
    ])
    expect(screen.getAllByRole('link', { name: 'WORK_ORDER #31' })[0]).toHaveAttribute('href', '/work-orders/31')
    expect(screen.queryByRole('link', { name: 'CUSTOMER #7' })).not.toBeInTheDocument()
    expect(queries).toEqual(['?page=0&size=20'])
  })

  it('sends every filter, puts it into the address and starts at the first page', async () => {
    const queries = serveLog([anEntry()])
    signInAs('admin')
    const { user, currentUrl } = renderApp('/audit-log?page=3')
    await screen.findByRole('navigation', { name: 'Pagination' })

    await user.type(screen.getByLabelText('Entity type'), 'work_order')
    await user.type(screen.getByLabelText('Entity id'), '31')
    await user.type(screen.getByLabelText('Actor'), 'admin')
    await user.type(screen.getByLabelText('From'), '2026-12-01')
    await user.type(screen.getByLabelText('To'), '2026-12-05')
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))

    await screen.findByRole('table', { name: 'Audit log' })
    expect(currentUrl()).toBe('/audit-log?entityType=WORK_ORDER&entityId=31&actor=admin&from=2026-12-01&to=2026-12-05')
    const expected = new URLSearchParams({
      entityType: 'WORK_ORDER',
      entityId: '31',
      actor: 'admin',
      from: startOf('2026-12-01'),
      to: endOf('2026-12-05'),
      page: '0',
      size: '20',
    })
    expect(queries).toEqual(['?page=2&size=20', `?${expected.toString()}`])

    await user.click(screen.getByRole('button', { name: 'Clear filters' }))
    expect(await screen.findByLabelText('Entity type')).toHaveValue('')
    expect(currentUrl()).toBe('/audit-log')
    expect(queries.at(-1)).toBe('?page=0&size=20')
  })

  it('pages through the entries and keeps the filters', async () => {
    const entries = Array.from({ length: 45 }, (_, index) => anEntry({ id: 45 - index, entityId: 31 }))
    const queries = serveLog(entries)
    signInAs('admin')
    const { user, currentUrl } = renderApp('/audit-log?entityType=WORK_ORDER&entityId=31')

    const pagination = await screen.findByRole('navigation', { name: 'Pagination' })
    expect(pagination).toHaveTextContent('Page 1 of 3 (45 entries)')
    await user.click(within(pagination).getByRole('button', { name: 'Next' }))
    await screen.findByText('Page 2 of 3 (45 entries)')
    await user.click(screen.getByRole('button', { name: 'Next' }))
    await screen.findByText('Page 3 of 3 (45 entries)')
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled()
    expect(rows()).toHaveLength(5)
    expect(currentUrl()).toBe('/audit-log?entityType=WORK_ORDER&entityId=31&page=3')
    expect(queries).toEqual([
      '?entityType=WORK_ORDER&entityId=31&page=0&size=20',
      '?entityType=WORK_ORDER&entityId=31&page=1&size=20',
      '?entityType=WORK_ORDER&entityId=31&page=2&size=20',
    ])
    // The form shows the filters of the address.
    expect(screen.getByLabelText('Entity type')).toHaveValue('WORK_ORDER')
    expect(screen.getByLabelText('Entity id')).toHaveValue('31')
  })

  it('blocks invalid filters on the client and sends nothing', async () => {
    const queries = serveLog([])
    signInAs('admin')
    const { user, currentUrl } = renderApp('/audit-log')
    await screen.findByText('No audit entries yet.')

    await user.type(screen.getByLabelText('Entity type'), 'work-order')
    await user.type(screen.getByLabelText('Entity id'), '0')
    await user.type(screen.getByLabelText('From'), '2026-12-10')
    await user.type(screen.getByLabelText('To'), '2026-12-01')
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))

    expect(screen.getByLabelText('Entity type')).toHaveAccessibleDescription(
      'For example WORK_ORDER. Use letters, digits and underscores, starting with a letter (at most 50), for example WORK_ORDER.',
    )
    expect(screen.getByLabelText('Entity id')).toHaveAccessibleDescription('Enter a whole number of 1 or more.')
    expect(screen.getByLabelText('From')).toHaveAccessibleDescription('The From date must be on or before the To date.')
    expect(screen.getByLabelText('To')).toHaveAttribute('aria-invalid', 'true')
    expect(currentUrl()).toBe('/audit-log')
    expect(queries).toEqual(['?page=0&size=20'])
  })

  it('ignores address values the server would refuse', async () => {
    const queries = serveLog([])
    signInAs('admin')
    renderApp('/audit-log?entityType=bad-type&entityId=-4&from=2026-02-30&page=x')

    expect(await screen.findByText('No audit entries yet.')).toBeInTheDocument()
    expect(queries).toEqual(['?page=0&size=20'])
  })

  it('says when no entry matches the filters', async () => {
    serveLog([])
    signInAs('admin')
    renderApp('/audit-log?actor=nobody')

    expect(await screen.findByText('No audit entries match these filters.')).toBeInTheDocument()
  })

  it('shows a server problem and loads the log again on request', async () => {
    let failed = false
    server.use(
      http.get('/api/audit-log', () => {
        if (failed) return HttpResponse.json(pageOf([anEntry()], 0, 20, 1))
        failed = true
        return problem(400, {
          type: 'urn:car-repair:problem:validation-error',
          title: 'Validation failed',
          detail: 'The request has invalid fields.',
        })
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/audit-log')

    expect(await screen.findByRole('alert')).toHaveTextContent('The request has invalid fields.')
    await user.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('table', { name: 'Audit log' })).toBeInTheDocument()
  })

  it('is opened filtered on the order from the order page', async () => {
    serveNoWorkflow()
    server.use(
      http.get('/api/work-orders/:id', () => HttpResponse.json(aWorkOrderDetail({ status: 'CLOSED' }))),
      http.get('/api/employees', () => HttpResponse.json(pageOf([aMechanic()], 0, 100, 1))),
      http.get('/api/services', () => HttpResponse.json(pageOf([], 0, 100, 0))),
      http.get('/api/parts', () => HttpResponse.json(pageOf([], 0, 100, 0))),
    )
    const queries = serveLog([anEntry()])
    signInAs('admin')
    const { user, currentUrl } = renderApp('/work-orders/31')

    await user.click(await screen.findByRole('link', { name: 'Audit log of this order' }))

    expect(await screen.findByRole('table', { name: 'Audit log' })).toBeInTheDocument()
    expect(currentUrl()).toBe('/audit-log?entityType=WORK_ORDER&entityId=31')
    expect(queries).toEqual(['?entityType=WORK_ORDER&entityId=31&page=0&size=20'])
  })

  it.each(['mechanic', 'customer'] as const)('is hidden from a %s', async (role) => {
    signInAs(role)
    renderApp('/audit-log')

    // No handler serves the log, so a page that tried to load it would fail the test.
    expect(await screen.findByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    const links = within(screen.getByRole('navigation', { name: 'Main' })).getAllByRole('link')
    expect(links.map((link) => link.textContent)).not.toContain('Audit log')
  })

  it('is in the navigation of an administrator', async () => {
    serveLog([])
    server.use(
      http.get('/api/work-orders', () => HttpResponse.json(pageOf([], 0, 20, 0))),
      http.get('/api/employees', () => HttpResponse.json(pageOf([], 0, 100, 0))),
    )
    signInAs('admin')
    const { user } = renderApp('/')

    await user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Audit log' }))
    expect(await screen.findByText('No audit entries yet.')).toBeInTheDocument()
  })
})
