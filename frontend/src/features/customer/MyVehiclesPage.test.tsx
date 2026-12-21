import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { aVehicle, pageOf } from '../customers/customerTestData'
import { serveEmptyWorkOrderList } from '../workorders/workOrderTestData'
import type { Vehicle } from '../vehicles/vehiclesApi'
import { OWN_CUSTOMER_ID } from './portalTestData'

function serveVehicles(respond: (page: number) => { items: Vehicle[]; total: number }): string[] {
  const queries: string[] = []
  server.use(
    http.get('/api/vehicles', ({ request }) => {
      const params = new URL(request.url).searchParams
      queries.push(params.toString())
      const page = Number(params.get('page'))
      const { items, total } = respond(page)
      return HttpResponse.json(pageOf(items, page, 20, total))
    }),
  )
  return queries
}

describe('MyVehiclesPage', () => {
  it('lists only the live vehicles the customer owns now', async () => {
    const queries = serveVehicles(() => ({
      items: [
        aVehicle({ id: 9, customerId: OWN_CUSTOMER_ID, make: 'Seat', model: 'Ibiza', modelYear: 2020, licensePlate: 'CAR-009', mileage: 45000, color: 'Red' }),
        // Sold to someone else, and a deleted one: never shown even if a response carried them.
        aVehicle({ id: 4, customerId: 8, make: 'Ford', model: 'Focus', licensePlate: 'SOLD-004' }),
        aVehicle({ id: 5, customerId: OWN_CUSTOMER_ID, make: 'Fiat', model: 'Punto', licensePlate: 'GONE-005', deleted: true, deletedAt: '2026-11-01T00:00:00Z' }),
      ],
      total: 3,
    }))
    signInAs('customer')
    renderApp('/portal/vehicles')

    const table = await screen.findByRole('table', { name: 'My vehicles' })
    expect(queries).toEqual([`customerId=${String(OWN_CUSTOMER_ID)}&page=0&size=20&sort=id`])
    const rows = within(table).getAllByRole('row').slice(1)
    expect(rows).toHaveLength(1)
    expect(rows[0]).toHaveTextContent('Seat Ibiza (2020)')
    expect(rows[0]).toHaveTextContent('CAR-009')
    expect(rows[0]).toHaveTextContent('45000 km')
    expect(rows[0]).toHaveTextContent('Red')
    expect(screen.queryByText('SOLD-004')).not.toBeInTheDocument()
    expect(screen.queryByText('GONE-005')).not.toBeInTheDocument()
    // Read-only: no edit, transfer or upload controls.
    expect(within(table).queryByRole('link')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /edit|delete|upload/i })).not.toBeInTheDocument()
  })

  it('pages through the vehicles', async () => {
    const queries = serveVehicles((page) => ({
      items: [aVehicle({ id: page === 0 ? 1 : 21, customerId: OWN_CUSTOMER_ID, licensePlate: page === 0 ? 'P1-001' : 'P2-021' })],
      total: 21,
    }))
    signInAs('customer')
    const { user, currentUrl } = renderApp('/portal/vehicles')

    expect(await screen.findByText('P1-001')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByText('P2-021')).toBeInTheDocument()
    expect(currentUrl()).toBe('/portal/vehicles?page=2')
    expect(queries[1]).toBe(`customerId=${String(OWN_CUSTOMER_ID)}&page=1&size=20&sort=id`)
  })

  it('shows an empty state', async () => {
    serveVehicles(() => ({ items: [], total: 0 }))
    signInAs('customer')
    renderApp('/portal/vehicles')
    expect(await screen.findByText('No vehicles are registered under your name.')).toBeInTheDocument()
  })

  it('shows a server problem and loads again on request', async () => {
    let calls = 0
    server.use(
      http.get('/api/vehicles', () => {
        calls += 1
        return calls === 1
          ? problem(500, { type: 'urn:car-repair:problem:internal-error', title: 'Internal Server Error', detail: 'Something failed.' })
          : HttpResponse.json(pageOf([], 0, 20, 0))
      }),
    )
    signInAs('customer')
    const { user } = renderApp('/portal/vehicles')

    expect(await screen.findByText('Something failed.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('No vehicles are registered under your name.')).toBeInTheDocument()
  })

  it('redirects a mechanic to their own start page', async () => {
    serveEmptyWorkOrderList()
    signInAs('mechanic')
    const { currentUrl } = renderApp('/portal/vehicles')

    expect(await screen.findByRole('heading', { name: 'My work orders' })).toBeInTheDocument()
    expect(currentUrl()).toBe('/mechanic/orders')
  })
})
