import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import type { PageResponse } from '../../api/types'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { aCustomer, aVehicle, aVisit, pageOf } from './customerTestData'
import type { Customer, Visit } from './customersApi'
import type { Vehicle } from '../vehicles/vehiclesApi'

interface CardData {
  customer?: Customer
  vehicles?: PageResponse<Vehicle>
  /** Visits per zero-based page index. */
  visits?: (page: number) => PageResponse<Visit>
}

/** Serves the three calls of the card for customer 1 and records the query strings they were made with. */
function serveCard({
  customer = aCustomer({ id: 1, fullName: 'Ann Smith' }),
  vehicles = pageOf([], 0, 100, 0),
  visits = () => pageOf([], 0, 10, 0),
}: CardData = {}) {
  const requests = { customer: 0, vehicles: [] as URLSearchParams[], visits: [] as URLSearchParams[] }
  server.use(
    http.get('/api/customers/1', () => {
      requests.customer += 1
      return HttpResponse.json(customer)
    }),
    http.get('/api/vehicles', ({ request }) => {
      requests.vehicles.push(new URL(request.url).searchParams)
      return HttpResponse.json(vehicles)
    }),
    http.get('/api/customers/1/work-orders', ({ request }) => {
      const params = new URL(request.url).searchParams
      requests.visits.push(params)
      return HttpResponse.json(visits(Number(params.get('page'))))
    }),
  )
  return requests
}

function timelineEntries(): HTMLElement[] {
  return within(screen.getByRole('list', { name: 'Visits' })).getAllByRole('listitem')
}

describe('CustomerCardPage', () => {
  it('shows the details, the vehicles with links and the visits newest first with status badges', async () => {
    const requests = serveCard({
      customer: aCustomer({
        id: 1,
        fullName: 'Ann Smith',
        phone: '+3725551234',
        email: 'ann@example.com',
        account: { id: 9, username: 'ann', enabled: true },
      }),
      vehicles: pageOf(
        [
          aVehicle({ id: 4, make: 'Toyota', model: 'Corolla', modelYear: 2018, licensePlate: 'ABC-123' }),
          aVehicle({ id: 5, make: 'Ford', model: 'Focus', modelYear: null, licensePlate: 'XYZ-987' }),
        ],
        0,
        100,
        2,
      ),
      visits: () =>
        pageOf(
          [
            aVisit({ id: 12, status: 'IN_PROGRESS', complaint: 'Brakes squeak', intakeDate: '2026-12-10T08:00:00Z', total: 120.5 }),
            aVisit({ id: 7, status: 'CLOSED', complaint: 'Oil change', intakeDate: '2026-11-02T08:00:00Z', total: 89.9 }),
            aVisit({ id: 3, status: 'CANCELLED', complaint: 'Noise', intakeDate: '2026-06-15T08:00:00Z', total: 0 }),
          ],
          0,
          10,
          3,
        ),
    })
    signInAs('admin')
    renderApp('/customers/1')

    expect(await screen.findByRole('heading', { name: 'Ann Smith' })).toBeInTheDocument()
    expect(screen.getByText('+3725551234')).toBeInTheDocument()
    expect(screen.getByText('ann@example.com')).toBeInTheDocument()
    expect(screen.getByText('ann')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Edit' })).toHaveAttribute('href', '/customers/1/edit')
    expect(screen.queryByText(/This customer was deleted/)).not.toBeInTheDocument()

    expect(await screen.findByRole('link', { name: 'Toyota Corolla (2018)' })).toHaveAttribute('href', '/vehicles/4')
    expect(screen.getByRole('link', { name: 'Ford Focus' })).toHaveAttribute('href', '/vehicles/5')
    expect(screen.getByRole('link', { name: 'Add vehicle' })).toHaveAttribute('href', '/vehicles/new?customerId=1')
    expect(screen.getByText(/ABC-123/)).toBeInTheDocument()

    await screen.findByRole('list', { name: 'Visits' })
    const entries = timelineEntries()
    expect(entries.map((entry) => within(entry).getByText(/^Order #/).textContent)).toEqual([
      'Order #12',
      'Order #7',
      'Order #3',
    ])
    expect(entries.map((entry) => entry.querySelector('time')?.getAttribute('dateTime'))).toEqual([
      '2026-12-10T08:00:00Z',
      '2026-11-02T08:00:00Z',
      '2026-06-15T08:00:00Z',
    ])
    const [first, second, third] = entries as [HTMLElement, HTMLElement, HTMLElement]
    expect(within(first).getByText('In progress')).toHaveClass('status-badge', 'status-in-progress')
    expect(within(second).getByText('Closed')).toHaveClass('status-badge', 'status-closed')
    expect(within(third).getByText('Cancelled')).toHaveClass('status-badge', 'status-cancelled')
    expect(within(first).getByText('Brakes squeak')).toBeInTheDocument()
    expect(within(first).getByText('Total: 120.50')).toBeInTheDocument()
    expect(within(second).getByText('Total: 89.90')).toBeInTheDocument()
    expect(within(third).getByText('Total: 0.00')).toBeInTheDocument()

    expect(requests.vehicles).toHaveLength(1)
    expect(Object.fromEntries(requests.vehicles[0] ?? [])).toEqual({ customerId: '1', page: '0', size: '100', sort: 'id' })
    expect(requests.visits).toHaveLength(1)
    expect(Object.fromEntries(requests.visits[0] ?? [])).toEqual({ page: '0', size: '10', sort: 'intakeDate,desc' })
  })

  it('shows empty states when the customer has no vehicles and no visits', async () => {
    serveCard()
    signInAs('admin')
    renderApp('/customers/1')

    expect(await screen.findByRole('heading', { name: 'Ann Smith' })).toBeInTheDocument()
    expect(await screen.findByText('No vehicles.')).toBeInTheDocument()
    expect(await screen.findByText('No visits yet.')).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Visits' })).not.toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Visit pages' })).not.toBeInTheDocument()
  })

  it('shows a deleted banner for a soft-deleted customer and still lists the visit history', async () => {
    serveCard({
      customer: aCustomer({ id: 1, fullName: 'Ann Smith', deleted: true, deletedAt: '2026-12-05T10:00:00Z' }),
      visits: () =>
        pageOf(
          [
            aVisit({
              id: 8,
              status: 'PAID',
              complaint: 'Clutch',
              vehicle: { ...aVisit().vehicle, licensePlate: 'OLD-111', deleted: true },
            }),
          ],
          0,
          10,
          1,
        ),
    })
    signInAs('admin')
    renderApp('/customers/1')

    expect(await screen.findByRole('heading', { name: 'Ann Smith' })).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent(/This customer was deleted on .+\. .*visit history stays readable/)
    expect(screen.queryByRole('link', { name: 'Edit' })).not.toBeInTheDocument()
    expect(await screen.findByText('No vehicles.')).toBeInTheDocument()

    await screen.findByRole('list', { name: 'Visits' })
    const [entry] = timelineEntries() as [HTMLElement]
    expect(within(entry).getByText('Paid')).toHaveClass('status-badge')
    expect(within(entry).getByText('Clutch')).toBeInTheDocument()
    expect(within(entry).getByText(/OLD-111 \(deleted\)/)).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Add vehicle' })).not.toBeInTheDocument()
  })

  it('pages through the visit history with the paginated endpoint', async () => {
    const requests = serveCard({
      visits: (page) =>
        page === 0
          ? pageOf(
              Array.from({ length: 10 }, (_, index) => aVisit({ id: 25 - index, complaint: `Visit ${String(25 - index)}` })),
              0,
              10,
              23,
            )
          : page === 1
            ? pageOf(
                Array.from({ length: 10 }, (_, index) => aVisit({ id: 15 - index, complaint: `Visit ${String(15 - index)}` })),
                1,
                10,
                23,
              )
            : pageOf([aVisit({ id: 5, complaint: 'Visit 5' }), aVisit({ id: 4, complaint: 'Visit 4' }), aVisit({ id: 3, complaint: 'Visit 3' })], 2, 10, 23),
    })
    signInAs('admin')
    const { user } = renderApp('/customers/1')

    expect(await screen.findByText('Visit 25')).toBeInTheDocument()
    expect(timelineEntries()).toHaveLength(10)
    const pages = screen.getByRole('navigation', { name: 'Visit pages' })
    expect(pages).toHaveTextContent('Page 1 of 3 (23 visits)')
    expect(within(pages).getByRole('button', { name: 'Newer' })).toBeDisabled()

    await user.click(within(pages).getByRole('button', { name: 'Older' }))
    expect(await screen.findByText('Visit 15')).toBeInTheDocument()
    expect(screen.queryByText('Visit 25')).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Older' }))
    expect(await screen.findByText('Visit 3')).toBeInTheDocument()
    expect(timelineEntries()).toHaveLength(3)
    expect(screen.getByRole('navigation', { name: 'Visit pages' })).toHaveTextContent('Page 3 of 3 (23 visits)')
    expect(screen.getByRole('button', { name: 'Older' })).toBeDisabled()

    await user.click(screen.getByRole('button', { name: 'Newer' }))
    expect(await screen.findByText('Visit 15')).toBeInTheDocument()

    expect(requests.visits.map((params) => params.get('page'))).toEqual(['0', '1', '2', '1'])
    expect(requests.visits.every((params) => params.get('size') === '10' && params.get('sort') === 'intakeDate,desc')).toBe(true)
    // Paging the timeline does not reload the customer or the vehicles.
    expect(requests.customer).toBe(1)
    expect(requests.vehicles).toHaveLength(1)
  })

  it('shows a failed history load and loads it again on request', async () => {
    let calls = 0
    serveCard()
    server.use(
      http.get('/api/customers/1/work-orders', () => {
        calls += 1
        return calls === 1
          ? problem(500, {
              type: 'urn:car-repair:problem:internal-error',
              title: 'Internal error',
              detail: 'An unexpected error occurred.',
            })
          : HttpResponse.json(pageOf([aVisit({ id: 2, complaint: 'Tyres' })], 0, 10, 1))
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/customers/1')

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('An unexpected error occurred.')
    await user.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await screen.findByText('Tyres')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('shows a failed vehicle load', async () => {
    serveCard()
    server.use(
      http.get('/api/vehicles', () =>
        problem(503, { type: 'urn:car-repair:problem:unavailable', title: 'Unavailable', detail: 'Try later.' }),
      ),
    )
    signInAs('admin')
    renderApp('/customers/1')

    expect(await screen.findByRole('alert')).toHaveTextContent('Try later.')
    expect(await screen.findByText('No visits yet.')).toBeInTheDocument()
  })

  it('shows the problem of an unknown customer and loads nothing else', async () => {
    server.use(
      http.get('/api/customers/99', () =>
        problem(404, {
          type: 'urn:car-repair:problem:resource-not-found',
          title: 'Resource not found',
          detail: 'Customer 99 was not found.',
        }),
      ),
    )
    signInAs('admin')
    renderApp('/customers/99')

    // Unhandled requests fail the test, so this also proves no vehicle or history call was made.
    expect(await screen.findByRole('alert')).toHaveTextContent('Customer 99 was not found.')
    expect(screen.getByRole('link', { name: 'Back to customers' })).toHaveAttribute('href', '/customers')
  })

  it('shows not found for an id that is not a number without calling the server', async () => {
    signInAs('admin')
    renderApp('/customers/abc')

    expect(await screen.findByRole('alert')).toHaveTextContent('The requested item was not found.')
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', async (role) => {
    signInAs(role)
    renderApp('/customers/1')

    expect(await screen.findByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Ann Smith' })).not.toBeInTheDocument()
  })
})

describe('CustomerListPage link to the card', () => {
  it('opens the customer card from the name in the list', async () => {
    serveCard()
    server.use(http.get('/api/customers', () => HttpResponse.json(pageOf([aCustomer({ id: 1, fullName: 'Ann Smith' })], 0, 20, 1))))
    signInAs('admin')
    const { user } = renderApp('/customers')

    await user.click(await screen.findByRole('link', { name: 'Ann Smith' }))

    expect(await screen.findByRole('heading', { name: 'Ann Smith' })).toBeInTheDocument()
    expect(await screen.findByText('No visits yet.')).toBeInTheDocument()
  })
})
