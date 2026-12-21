import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { writeSession } from '../../api/session'
import { problem, TEST_USERS, tokenFor } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import { serveEmptyWorkOrderList } from '../workorders/workOrderTestData'
import type { CustomerOrder } from './portalApi'
import { aCustomerOrder, OWN_CUSTOMER_ID } from './portalTestData'

interface Request {
  path: string
  query: string
}

function serveOrders(respond: (page: number) => { items: CustomerOrder[]; total: number }): Request[] {
  const requests: Request[] = []
  server.use(
    http.get('/api/customers/:id/work-orders', ({ request }) => {
      const url = new URL(request.url)
      requests.push({ path: url.pathname, query: url.searchParams.toString() })
      const page = Number(url.searchParams.get('page'))
      const { items, total } = respond(page)
      return HttpResponse.json(pageOf(items, page, 10, total))
    }),
  )
  return requests
}

describe('CustomerOrdersPage', () => {
  it('shows only the orders placed under the customer, read-only with status and total', async () => {
    const requests = serveOrders(() => ({
      items: [
        aCustomerOrder({ id: 31, status: 'READY', total: 119.3 }),
        aCustomerOrder({ id: 12, status: 'CLOSED', total: 89.9 }),
        // Not placed under this customer (for example the previous owner's order of a bought car); never shown.
        aCustomerOrder({ id: 5, customer: { id: 8, fullName: 'Previous Owner', deleted: false } }),
      ],
      total: 3,
    }))
    signInAs('customer')
    renderApp('/portal/orders')

    const table = await screen.findByRole('table', { name: 'My orders' })
    expect(requests).toEqual([
      { path: `/api/customers/${String(OWN_CUSTOMER_ID)}/work-orders`, query: 'page=0&size=10&sort=intakeDate%2Cdesc' },
    ])
    const links = within(table).getAllByRole('link')
    expect(links.map((link) => link.textContent)).toEqual(['Order #31', 'Order #12'])
    expect(links[0]).toHaveAttribute('href', '/portal/orders/31')
    expect(within(table).getByText('Ready')).toBeInTheDocument()
    expect(within(table).getByText('119.30')).toBeInTheDocument()
    expect(within(table).getByText('89.90')).toBeInTheDocument()
    expect(screen.queryByText('Order #5')).not.toBeInTheDocument()
    expect(screen.queryByText('Previous Owner')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /new|edit|delete/i })).not.toBeInTheDocument()
  })

  it('pages through the orders with the paginated endpoint', async () => {
    const requests = serveOrders((page) => ({ items: [aCustomerOrder({ id: page === 0 ? 30 : 10 })], total: 12 }))
    signInAs('customer')
    const { user, currentUrl } = renderApp('/portal/orders')

    expect(await screen.findByRole('link', { name: 'Order #30' })).toBeInTheDocument()
    expect(screen.getByText('Page 1 of 2 (12 orders)')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Next' }))

    expect(await screen.findByRole('link', { name: 'Order #10' })).toBeInTheDocument()
    expect(currentUrl()).toBe('/portal/orders?page=2')
    expect(requests.map((request) => request.query)).toEqual([
      'page=0&size=10&sort=intakeDate%2Cdesc',
      'page=1&size=10&sort=intakeDate%2Cdesc',
    ])
  })

  it('shows an empty state', async () => {
    serveOrders(() => ({ items: [], total: 0 }))
    signInAs('customer')
    renderApp('/portal/orders')
    expect(await screen.findByText('You have no orders yet.')).toBeInTheDocument()
  })

  it('shows the problem when the orders cannot be loaded', async () => {
    server.use(
      http.get('/api/customers/:id/work-orders', () =>
        problem(403, { type: 'urn:car-repair:problem:access-denied', title: 'Forbidden', detail: 'Access is denied' }),
      ),
    )
    signInAs('customer')
    renderApp('/portal/orders')
    expect(await screen.findByText('Access is denied')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument()
  })

  it('asks nothing of the server for a customer login without a customer record', () => {
    const { password: _password, ...user } = TEST_USERS.customer
    writeSession({ token: tokenFor(user.username), expiresAt: Date.now() + 3_600_000, user: { ...user, customerId: null } })
    renderApp('/portal/orders')

    expect(screen.getByRole('alert')).toHaveTextContent('Your login is not linked to a customer record.')
  })

  it('redirects an administrator and a mechanic to their own start pages', async () => {
    serveEmptyWorkOrderList()
    signInAs('admin')
    const admin = renderApp('/portal/orders')
    expect(await screen.findByRole('heading', { name: 'Work orders' })).toBeInTheDocument()
    expect(admin.currentUrl()).toBe('/work-orders')
    admin.unmount()

    signInAs('mechanic')
    const mechanic = renderApp('/portal/orders')
    expect(await screen.findByRole('heading', { name: 'My work orders' })).toBeInTheDocument()
    expect(mechanic.currentUrl()).toBe('/mechanic/orders')
  })
})
