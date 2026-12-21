import { screen, waitFor, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { aVehicle, pageOf } from '../customers/customerTestData'
import { WORK_ORDER_PAGE_SIZE } from './WorkOrderListPage'
import { aMechanic, aVehicleCandidate, aWorkOrder } from './workOrderTestData'
import type { WorkOrderListItem } from './workOrdersApi'

const MECHANICS = [aMechanic({ id: 2, fullName: 'Mike Brown' }), aMechanic({ id: 3, fullName: 'Nina Gray', active: false })]

/** Local midnight of a day and the last millisecond of a day, as the page sends them (UTC instants). */
function startOf(year: number, month: number, day: number): string {
  return new Date(year, month - 1, day).toISOString()
}

function endOf(year: number, month: number, day: number): string {
  return new Date(year, month - 1, day, 23, 59, 59, 999).toISOString()
}

/** The query of every `GET /api/work-orders` the page sent, in order, as plain objects. */
function serveWorkOrders(
  respond: (params: URLSearchParams) => Response = (params) =>
    HttpResponse.json(pageOf([aWorkOrder()], Number(params.get('page')), WORK_ORDER_PAGE_SIZE, 1)),
): Record<string, string>[] {
  const requests: Record<string, string>[] = []
  server.use(
    http.get('/api/work-orders', ({ request }) => {
      const params = new URL(request.url).searchParams
      requests.push(Object.fromEntries(params))
      return respond(params)
    }),
  )
  return requests
}

function serveMechanics(): URLSearchParams[] {
  const requests: URLSearchParams[] = []
  server.use(
    http.get('/api/employees', ({ request }) => {
      requests.push(new URL(request.url).searchParams)
      return HttpResponse.json(pageOf(MECHANICS, 0, 100, MECHANICS.length))
    }),
  )
  return requests
}

const DEFAULT_QUERY = { page: '0', size: '20', sort: 'intakeDate,desc' }

async function waitForRequests(requests: unknown[], count: number) {
  await waitFor(() => {
    expect(requests).toHaveLength(count)
  })
}

async function openList(path = '/work-orders') {
  signInAs('admin')
  const rendered = renderApp(path)
  await screen.findByRole('option', { name: 'Mike Brown' })
  return rendered
}

function rowOf(orderLabel: string): HTMLElement {
  const row = screen.getByRole('link', { name: orderLabel }).closest('tr')
  if (row === null) throw new Error(`No row for ${orderLabel}`)
  return row
}

describe('WorkOrderListPage', () => {
  it('shows the first page newest first with each order, its links and the pagination', async () => {
    const orders: WorkOrderListItem[] = [
      aWorkOrder({ id: 31, status: 'IN_PROGRESS', intakeDate: '2026-12-10T08:30:00Z', total: 120.5 }),
      aWorkOrder({
        id: 12,
        status: 'CANCELLED',
        intakeDate: '2026-11-02T10:00:00Z',
        customer: { id: 5, fullName: 'Bob Jones', deleted: true },
        vehicle: { ...aWorkOrder().vehicle, id: 9, make: 'Ford', model: 'Focus', licensePlate: 'XYZ-9', deleted: true },
        mechanic: null,
        total: 0,
      }),
    ]
    const requests = serveWorkOrders(() => HttpResponse.json(pageOf(orders, 0, 20, 2)))
    const mechanicRequests = serveMechanics()
    await openList()

    expect(await screen.findByRole('link', { name: 'Order #31' })).toHaveAttribute('href', '/work-orders/31')
    expect(requests).toEqual([DEFAULT_QUERY])
    expect(Object.fromEntries(mechanicRequests[0] ?? [])).toEqual({ role: 'MECHANIC', page: '0', size: '100', sort: 'fullName' })

    const first = rowOf('Order #31')
    expect(within(first).getByText('In progress')).toHaveClass('status-badge', 'status-in-progress')
    expect(within(first).getByRole('link', { name: 'Ann Smith' })).toHaveAttribute('href', '/customers/1')
    expect(within(first).getByRole('link', { name: 'Toyota Corolla, ABC-004' })).toHaveAttribute('href', '/vehicles/4')
    expect(within(first).getByText('Mike Brown')).toBeInTheDocument()
    expect(within(first).getByText('120.50')).toBeInTheDocument()
    expect(first.querySelector('time')).toHaveAttribute('dateTime', '2026-12-10T08:30:00Z')

    const second = rowOf('Order #12')
    expect(within(second).getByText('Cancelled')).toBeInTheDocument()
    expect(second).toHaveTextContent('Bob Jones (deleted)')
    expect(within(second).getByRole('link', { name: 'Ford Focus, XYZ-9 (deleted)' })).toBeInTheDocument()
    expect(within(second).getByText('Unassigned')).toBeInTheDocument()
    expect(within(second).getByText('0.00')).toBeInTheDocument()

    expect(screen.getByRole('columnheader', { name: /Intake/ })).toHaveAttribute('aria-sort', 'descending')
    const pagination = screen.getByRole('navigation', { name: 'Pagination' })
    expect(pagination).toHaveTextContent('Page 1 of 1 (2 work orders)')
    expect(within(pagination).getByRole('button', { name: 'Previous' })).toBeDisabled()
    expect(within(pagination).getByRole('button', { name: 'Next' })).toBeDisabled()
  })

  it('sends the status filter and puts it into the address', async () => {
    const requests = serveWorkOrders()
    serveMechanics()
    const { user, currentUrl } = await openList()
    await waitForRequests(requests, 1)

    await user.selectOptions(screen.getByLabelText('Status'), 'Ready')
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))

    await waitForRequests(requests, 2)
    expect(requests[1]).toEqual({ ...DEFAULT_QUERY, status: 'READY' })
    expect(currentUrl()).toBe('/work-orders?status=READY')
  })

  it('sends the date range as inclusive instants from local midnight to the end of the last day', async () => {
    const requests = serveWorkOrders()
    serveMechanics()
    const { user, currentUrl } = await openList()
    await waitForRequests(requests, 1)

    await user.type(screen.getByLabelText('From'), '2026-12-01')
    await user.type(screen.getByLabelText('To'), '2026-12-05')
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))

    await waitForRequests(requests, 2)
    expect(requests[1]).toEqual({ ...DEFAULT_QUERY, from: startOf(2026, 12, 1), to: endOf(2026, 12, 5) })
    expect(currentUrl()).toBe('/work-orders?from=2026-12-01&to=2026-12-05')
  })

  it('accepts an open-ended range and a single day', async () => {
    const requests = serveWorkOrders()
    serveMechanics()
    const { user, currentUrl } = await openList()
    await waitForRequests(requests, 1)

    await user.type(screen.getByLabelText('From'), '2026-12-03')
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))
    await waitForRequests(requests, 2)
    expect(requests[1]).toEqual({ ...DEFAULT_QUERY, from: startOf(2026, 12, 3) })

    await user.type(screen.getByLabelText('To'), '2026-12-03')
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))
    await waitForRequests(requests, 3)
    expect(requests[2]).toEqual({ ...DEFAULT_QUERY, from: startOf(2026, 12, 3), to: endOf(2026, 12, 3) })
    expect(currentUrl()).toBe('/work-orders?from=2026-12-03&to=2026-12-03')
  })

  it('sends the mechanic filter, listing inactive mechanics too', async () => {
    const requests = serveWorkOrders()
    serveMechanics()
    const { user, currentUrl } = await openList()
    await waitForRequests(requests, 1)

    expect(screen.getByRole('option', { name: 'Nina Gray (inactive)' })).toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText('Mechanic'), 'Mike Brown')
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))

    await waitForRequests(requests, 2)
    expect(requests[1]).toEqual({ ...DEFAULT_QUERY, mechanicId: '2' })
    expect(currentUrl()).toBe('/work-orders?mechanicId=2')
  })

  it('finds a vehicle by plate and sends the vehicle filter', async () => {
    const requests = serveWorkOrders()
    serveMechanics()
    const searches: Record<string, string>[] = []
    server.use(
      http.get('/api/search', ({ request }) => {
        searches.push(Object.fromEntries(new URL(request.url).searchParams))
        return HttpResponse.json({
          customers: pageOf([], 0, 10, 0),
          vehicles: pageOf([aVehicleCandidate({ id: 4 }), aVehicleCandidate({ id: 8, licensePlate: 'ABC-888' })], 0, 10, 2),
        })
      }),
    )
    const { user, currentUrl } = await openList()
    await waitForRequests(requests, 1)

    await user.type(screen.getByLabelText('Find vehicle'), 'A')
    await user.click(screen.getByRole('button', { name: 'Search' }))
    expect(screen.getByText('Enter at least 2 characters of a plate or VIN.')).toBeInTheDocument()
    expect(searches).toHaveLength(0)

    await user.type(screen.getByLabelText('Find vehicle'), 'BC{Enter}')
    const matches = await screen.findByRole('list', { name: 'Matching vehicles' })
    expect(searches).toEqual([{ q: 'ABC', page: '0', size: '10' }])
    // Enter searched; it did not apply the filters.
    expect(requests).toHaveLength(1)

    await user.click(within(matches).getByRole('button', { name: 'Choose Toyota Corolla, ABC-888' }))
    expect(screen.getByText('Vehicle: Toyota Corolla, ABC-888')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))

    await waitForRequests(requests, 2)
    expect(requests[1]).toEqual({ ...DEFAULT_QUERY, vehicleId: '8' })
    expect(currentUrl()).toBe('/work-orders?vehicleId=8')
    expect(screen.getByText('Vehicle: Toyota Corolla, ABC-888')).toBeInTheDocument()
  })

  it('combines all filters, starts again at the first page and clears them', async () => {
    const requests = serveWorkOrders((params) =>
      HttpResponse.json(pageOf([aWorkOrder()], Number(params.get('page')), WORK_ORDER_PAGE_SIZE, 45)),
    )
    serveMechanics()
    server.use(
      http.get('/api/search', () =>
        HttpResponse.json({ customers: pageOf([], 0, 10, 0), vehicles: pageOf([aVehicleCandidate({ id: 4 })], 0, 10, 1) }),
      ),
    )
    const { user, currentUrl } = await openList('/work-orders?page=2&sort=total,asc')
    await waitForRequests(requests, 1)
    expect(requests[0]).toEqual({ page: '1', size: '20', sort: 'total,asc' })

    await user.selectOptions(screen.getByLabelText('Status'), 'In progress')
    await user.type(screen.getByLabelText('From'), '2026-11-01')
    await user.type(screen.getByLabelText('To'), '2026-11-30')
    await user.selectOptions(screen.getByLabelText('Mechanic'), 'Nina Gray (inactive)')
    await user.type(screen.getByLabelText('Find vehicle'), 'ABC-004{Enter}')
    await user.click(await screen.findByRole('button', { name: 'Choose Toyota Corolla, ABC-004' }))
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))

    await waitForRequests(requests, 2)
    expect(requests[1]).toEqual({
      page: '0',
      size: '20',
      sort: 'total,asc',
      status: 'IN_PROGRESS',
      from: startOf(2026, 11, 1),
      to: endOf(2026, 11, 30),
      mechanicId: '3',
      vehicleId: '4',
    })
    expect(currentUrl()).toBe(
      '/work-orders?status=IN_PROGRESS&from=2026-11-01&to=2026-11-30&mechanicId=3&vehicleId=4&sort=total%2Casc',
    )

    await user.click(screen.getByRole('button', { name: 'Clear filters' }))
    await waitForRequests(requests, 3)
    expect(requests[2]).toEqual({ page: '0', size: '20', sort: 'total,asc' })
    expect(currentUrl()).toBe('/work-orders?sort=total%2Casc')
    expect(screen.getByLabelText('Status')).toHaveValue('')
    expect(screen.getByLabelText('From')).toHaveValue('')
    expect(screen.getByLabelText('Mechanic')).toHaveValue('')
    expect(screen.getByText('Any vehicle')).toBeInTheDocument()
  })

  it('restores the filters, page and sort from the address after a reload', async () => {
    const requests = serveWorkOrders((params) =>
      HttpResponse.json(pageOf([aWorkOrder()], Number(params.get('page')), WORK_ORDER_PAGE_SIZE, 45)),
    )
    serveMechanics()
    server.use(
      http.get('/api/search', () =>
        HttpResponse.json({ customers: pageOf([], 0, 10, 0), vehicles: pageOf([aVehicleCandidate({ id: 4 })], 0, 10, 1) }),
      ),
    )
    const vehicleRequests: string[] = []
    server.use(
      http.get('/api/vehicles/:id', ({ params }) => {
        vehicleRequests.push(String(params.id))
        return HttpResponse.json(aVehicle({ id: 4, licensePlate: 'ABC-004' }))
      }),
    )
    const first = await openList()
    await waitForRequests(requests, 1)
    await first.user.selectOptions(screen.getByLabelText('Status'), 'On hold')
    await first.user.type(screen.getByLabelText('From'), '2026-12-01')
    await first.user.type(screen.getByLabelText('To'), '2026-12-31')
    await first.user.selectOptions(screen.getByLabelText('Mechanic'), 'Mike Brown')
    await first.user.type(screen.getByLabelText('Find vehicle'), 'ABC{Enter}')
    await first.user.click(await screen.findByRole('button', { name: 'Choose Toyota Corolla, ABC-004' }))
    await first.user.click(screen.getByRole('button', { name: 'Apply filters' }))
    await waitForRequests(requests, 2)
    await first.user.click(await screen.findByRole('button', { name: 'Next' }))
    await waitForRequests(requests, 3)
    const before = requests[2]
    const address = first.currentUrl()
    expect(address).toBe('/work-orders?status=ON_HOLD&from=2026-12-01&to=2026-12-31&mechanicId=2&vehicleId=4&page=2')
    // Choosing from the search named the vehicle; nothing was fetched for it.
    expect(vehicleRequests).toHaveLength(0)

    // A reload starts the application again at the same address.
    first.unmount()
    requests.length = 0
    await openList(address)

    await waitForRequests(requests, 1)
    expect(requests[0]).toEqual(before)
    expect(screen.getByLabelText('Status')).toHaveValue('ON_HOLD')
    expect(screen.getByLabelText('From')).toHaveValue('2026-12-01')
    expect(screen.getByLabelText('To')).toHaveValue('2026-12-31')
    expect(screen.getByLabelText('Mechanic')).toHaveValue('2')
    expect(await screen.findByText('Vehicle: Toyota Corolla, ABC-004')).toBeInTheDocument()
    expect(vehicleRequests).toEqual(['4'])
    expect(await screen.findByText('Page 2 of 3 (45 work orders)')).toBeInTheDocument()
  })

  it('ignores address values it cannot read', async () => {
    const requests = serveWorkOrders()
    serveMechanics()
    await openList('/work-orders?status=FIXED&from=2026-02-30&to=yesterday&mechanicId=0&vehicleId=-4&page=x&sort=complaint,asc')

    await waitForRequests(requests, 1)
    expect(requests[0]).toEqual(DEFAULT_QUERY)
  })

  it('requests the next and previous page and keeps the filters', async () => {
    const requests = serveWorkOrders((params) => {
      const page = Number(params.get('page'))
      return HttpResponse.json(pageOf([aWorkOrder({ id: 100 + page })], page, WORK_ORDER_PAGE_SIZE, 45))
    })
    serveMechanics()
    const { user, currentUrl } = await openList('/work-orders?status=READY')

    expect(await screen.findByText('Page 1 of 3 (45 work orders)')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('link', { name: 'Order #101' })).toBeInTheDocument()
    expect(currentUrl()).toBe('/work-orders?status=READY&page=2')
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('link', { name: 'Order #102' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Previous' }))
    expect(await screen.findByRole('link', { name: 'Order #101' })).toBeInTheDocument()

    expect(requests.map((query) => query.page)).toEqual(['0', '1', '2', '1'])
    expect(requests.every((query) => query.status === 'READY' && query.size === '20')).toBe(true)
  })

  it('sorts by a column, reverses it on a second click and starts again at the first page', async () => {
    const requests = serveWorkOrders((params) =>
      HttpResponse.json(pageOf([aWorkOrder()], Number(params.get('page')), WORK_ORDER_PAGE_SIZE, 45)),
    )
    serveMechanics()
    const { user, currentUrl } = await openList('/work-orders?page=3')
    await screen.findByRole('link', { name: 'Order #1' })

    await user.click(screen.getByRole('button', { name: 'Total' }))
    await waitForRequests(requests, 2)
    expect(requests[1]).toEqual({ page: '0', size: '20', sort: 'total,desc' })
    expect(currentUrl()).toBe('/work-orders?sort=total%2Cdesc')
    await waitFor(() => {
      expect(screen.getByRole('columnheader', { name: /Total/ })).toHaveAttribute('aria-sort', 'descending')
    })
    expect(screen.getByRole('columnheader', { name: /Intake/ })).toHaveAttribute('aria-sort', 'none')

    await user.click(screen.getByRole('button', { name: /Total/ }))
    await waitForRequests(requests, 3)
    expect(requests[2]).toEqual({ page: '0', size: '20', sort: 'total,asc' })

    await user.click(screen.getByRole('button', { name: 'Status' }))
    await waitForRequests(requests, 4)
    expect(requests[3]).toEqual({ page: '0', size: '20', sort: 'status,asc' })

    await user.click(screen.getByRole('button', { name: 'Intake' }))
    await waitForRequests(requests, 5)
    expect(requests[4]).toEqual(DEFAULT_QUERY)
    expect(currentUrl()).toBe('/work-orders')

    await user.click(screen.getByRole('button', { name: /Intake/ }))
    await waitForRequests(requests, 6)
    expect(requests[5]).toEqual({ page: '0', size: '20', sort: 'intakeDate,asc' })
  })

  it('blocks a From day after the To day on the client and sends nothing', async () => {
    const requests = serveWorkOrders()
    serveMechanics()
    const { user, currentUrl } = await openList()
    await waitForRequests(requests, 1)

    await user.type(screen.getByLabelText('From'), '2026-12-10')
    await user.type(screen.getByLabelText('To'), '2026-12-01')
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))

    const from = screen.getByLabelText('From')
    expect(from).toHaveAttribute('aria-invalid', 'true')
    expect(from).toHaveAccessibleDescription('The From date must be on or before the To date.')
    expect(currentUrl()).toBe('/work-orders')
    expect(requests).toHaveLength(1)

    // Fixing the range applies it.
    await user.clear(screen.getByLabelText('To'))
    await user.type(screen.getByLabelText('To'), '2026-12-10')
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))
    await waitForRequests(requests, 2)
    expect(requests[1]).toEqual({ ...DEFAULT_QUERY, from: startOf(2026, 12, 10), to: endOf(2026, 12, 10) })
    expect(screen.getByLabelText('From')).toHaveAttribute('aria-invalid', 'false')
  })

  it('does not send an inverted range that arrives in the address', async () => {
    const requests = serveWorkOrders()
    serveMechanics()
    await openList('/work-orders?from=2026-12-10&to=2026-12-01')

    expect(screen.getByText(/The From date must be on or before the To date\. Change the dates/)).toBeInTheDocument()
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
    expect(requests).toHaveLength(0)
  })

  it('shows empty states with and without filters', async () => {
    serveWorkOrders(() => HttpResponse.json(pageOf([], 0, 20, 0)))
    serveMechanics()
    const { user } = await openList()

    expect(await screen.findByText('No work orders yet.')).toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText('Status'), 'Paid')
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))
    expect(await screen.findByText('No work orders match these filters.')).toBeInTheDocument()
  })

  it('shows a server problem and loads the list again on request', async () => {
    let fail = true
    const requests = serveWorkOrders(() =>
      fail
        ? problem(400, {
            type: 'urn:car-repair:problem:validation-error',
            title: 'Validation failed',
            detail: 'The request has invalid fields.',
          })
        : HttpResponse.json(pageOf([aWorkOrder({ id: 7 })], 0, 20, 1)),
    )
    serveMechanics()
    const { user } = await openList()

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('The request has invalid fields.')
    fail = false
    await user.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await screen.findByRole('link', { name: 'Order #7' })).toBeInTheDocument()
    expect(requests).toHaveLength(2)
  })

  it('still filters when the mechanics cannot be loaded', async () => {
    const requests = serveWorkOrders()
    server.use(
      http.get('/api/employees', () =>
        problem(403, { type: 'urn:car-repair:problem:forbidden', title: 'Forbidden', detail: 'Access is denied' }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/work-orders?mechanicId=2')

    expect(await screen.findByText('Access is denied')).toBeInTheDocument()
    expect(screen.getByLabelText('Mechanic')).toHaveValue('2')
    expect(screen.getByRole('option', { name: 'Mechanic #2' })).toBeInTheDocument()
    await waitForRequests(requests, 1)
    expect(requests[0]).toEqual({ ...DEFAULT_QUERY, mechanicId: '2' })

    await user.selectOptions(screen.getByLabelText('Status'), 'Closed')
    await user.click(screen.getByRole('button', { name: 'Apply filters' }))
    await waitForRequests(requests, 2)
    expect(requests[1]).toEqual({ ...DEFAULT_QUERY, mechanicId: '2', status: 'CLOSED' })
  })

  it.each([['mechanic' as const], ['customer' as const]])('is not available to a %s', (role) => {
    signInAs(role)
    renderApp('/work-orders')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Work orders' })).not.toBeInTheDocument()
  })
})
