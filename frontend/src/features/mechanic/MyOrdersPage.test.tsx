import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { serveEmptyCustomerOrders } from '../customer/portalTestData'
import { pageOf } from '../customers/customerTestData'
import { aWorkOrder, serveEmptyWorkOrderList } from '../workorders/workOrderTestData'
import type { WorkOrderListItem } from '../workorders/workOrdersApi'

/** Serves `GET /api/work-orders` with `respond` and records every query string. */
function serveList(respond: (params: URLSearchParams) => WorkOrderListItem[] | { total: number; items: WorkOrderListItem[] }): string[] {
  const queries: string[] = []
  server.use(
    http.get('/api/work-orders', ({ request }) => {
      const params = new URL(request.url).searchParams
      queries.push(params.toString())
      const answer = respond(params)
      const items = Array.isArray(answer) ? answer : answer.items
      const total = Array.isArray(answer) ? answer.length : answer.total
      return HttpResponse.json(pageOf(items, Number(params.get('page')), 20, total))
    }),
  )
  return queries
}

describe('MyOrdersPage', () => {
  it('lists the assigned orders with links to the workspace, without totals or customer links', async () => {
    const queries = serveList(() => [
      aWorkOrder({ id: 31, status: 'IN_PROGRESS', complaint: 'Brakes squeak' }),
      aWorkOrder({ id: 12, status: 'WORK_ORDER', complaint: 'Oil leak' }),
    ])
    signInAs('mechanic')
    renderApp('/mechanic/orders')

    const table = await screen.findByRole('table', { name: 'My work orders' })
    expect(within(table).getByRole('link', { name: 'Order #31' })).toHaveAttribute('href', '/mechanic/orders/31')
    expect(within(table).getByRole('link', { name: 'Order #12' })).toHaveAttribute('href', '/mechanic/orders/12')
    expect(within(table).getByText('In progress')).toBeInTheDocument()
    expect(within(table).getByText('Brakes squeak')).toBeInTheDocument()
    expect(within(table).getAllByText('Ann Smith')).toHaveLength(2)
    expect(within(table).queryByRole('link', { name: 'Ann Smith' })).not.toBeInTheDocument()
    expect(within(table).queryByRole('columnheader', { name: 'Total' })).not.toBeInTheDocument()
    expect(within(table).queryByText('120.50')).not.toBeInTheDocument()
    // The server narrows the list to the caller; no mechanic filter is sent.
    expect(queries).toEqual(['page=0&size=20&sort=intakeDate%2Cdesc'])
  })

  it('filters by status and pages through the list, keeping both in the address', async () => {
    const queries = serveList((params) => ({
      total: 25,
      items: [aWorkOrder({ id: params.get('page') === '1' ? 21 : 1, status: 'ON_HOLD' })],
    }))
    signInAs('mechanic')
    const { user, currentUrl } = renderApp('/mechanic/orders')
    await screen.findByRole('link', { name: 'Order #1' })

    await user.selectOptions(screen.getByLabelText('Status'), 'On hold')
    await screen.findByRole('link', { name: 'Order #1' })
    expect(currentUrl()).toBe('/mechanic/orders?status=ON_HOLD')

    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('link', { name: 'Order #21' })).toBeInTheDocument()
    expect(currentUrl()).toBe('/mechanic/orders?status=ON_HOLD&page=2')
    expect(screen.getByText('Page 2 of 2 (25 work orders)')).toBeInTheDocument()
    expect(queries).toEqual([
      'page=0&size=20&sort=intakeDate%2Cdesc',
      'status=ON_HOLD&page=0&size=20&sort=intakeDate%2Cdesc',
      'status=ON_HOLD&page=1&size=20&sort=intakeDate%2Cdesc',
    ])
  })

  it('says when nothing is assigned and shows a server problem with a retry', async () => {
    let calls = 0
    server.use(
      http.get('/api/work-orders', () => {
        calls += 1
        return calls === 1
          ? problem(500, { type: 'urn:car-repair:problem:internal-error', title: 'Internal Server Error', detail: 'Something failed.' })
          : HttpResponse.json(pageOf([], 0, 20, 0))
      }),
    )
    signInAs('mechanic')
    const { user } = renderApp('/mechanic/orders')

    expect(await screen.findByText('Something failed.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('No work orders are assigned to you.')).toBeInTheDocument()
  })

  it('redirects an administrator to the work order table', async () => {
    serveEmptyWorkOrderList()
    signInAs('admin')
    const { currentUrl } = renderApp('/mechanic/orders')

    expect(await screen.findByRole('heading', { name: 'Work orders' })).toBeInTheDocument()
    expect(currentUrl()).toBe('/work-orders')
  })

  it('redirects a customer to their own orders', async () => {
    serveEmptyCustomerOrders()
    signInAs('customer')
    const { currentUrl } = renderApp('/mechanic/orders')

    expect(await screen.findByRole('heading', { name: 'My orders' })).toBeInTheDocument()
    expect(currentUrl()).toBe('/portal/orders')
    expect(screen.queryByRole('link', { name: 'My work orders' })).not.toBeInTheDocument()
  })
})
