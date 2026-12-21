import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import { serveEmptyWorkOrderList } from '../workorders/workOrderTestData'
import type { CustomerOrderDetail, CustomerPayment } from './portalApi'
import { aCustomerLineItem, aCustomerOrderDetail, aCustomerPayment } from './portalTestData'

interface Calls {
  paymentQueries: string[]
  staffOnly: string[]
}

/**
 * Serves the customer's order and its payments. Staff-only endpoints (notes, photos, transitions) answer 403 as the server
 * does for a customer, and are recorded so a test can prove the page never asks for them.
 */
function serveOrder(order: CustomerOrderDetail & { diagnosticNotes?: string }, payments: (page: number) => { items: CustomerPayment[]; total: number }): Calls {
  const calls: Calls = { paymentQueries: [], staffOnly: [] }
  const denied = ({ request }: { request: Request }) => {
    calls.staffOnly.push(new URL(request.url).pathname)
    return problem(403, { type: 'urn:car-repair:problem:access-denied', title: 'Forbidden', detail: 'Access is denied' })
  }
  server.use(
    http.get('/api/work-orders/:id', () => HttpResponse.json(order)),
    http.get('/api/work-orders/:id/payments', ({ request }) => {
      const params = new URL(request.url).searchParams
      calls.paymentQueries.push(params.toString())
      const page = Number(params.get('page'))
      const { items, total } = payments(page)
      return HttpResponse.json(pageOf(items, page, 10, total))
    }),
    http.get('/api/work-orders/:id/photos', denied),
    http.get('/api/work-orders/:id/allowed-transitions', denied),
    http.put('/api/work-orders/:id/diagnostic-notes', denied),
  )
  return calls
}

const READY_ORDER = aCustomerOrderDetail({
  status: 'READY',
  lineItems: [
    aCustomerLineItem({ id: 1, kind: 'SERVICE', code: 'BRK', name: 'Brake service', quantity: 2, unitPrice: 50, lineTotal: 100 }),
    aCustomerLineItem({ id: 2, kind: 'PART', code: 'BF-1', name: 'Brake fluid', quantity: 1.5, unitPrice: 12.99, lineTotal: 19.49 }),
  ],
  total: 119.49,
  outstandingBalance: 69.49,
})

describe('MyOrderPage', () => {
  it('shows status, items, total and payments read-only, without notes or photos', async () => {
    // Even if a response carried notes, the customer page has no place for them.
    const calls = serveOrder({ ...READY_ORDER, diagnosticNotes: 'Internal: customer ignored the warning light' }, () => ({
      items: [aCustomerPayment({ id: 4, amount: 50, paidAt: '2026-12-02T15:00:00Z' })],
      total: 1,
    }))
    signInAs('customer')
    renderApp('/portal/orders/31')

    expect(await screen.findByRole('heading', { name: 'Order #31' })).toBeInTheDocument()
    expect(await screen.findByText('Ready')).toBeInTheDocument()
    expect(screen.getByText('Seat Ibiza (2020), CAR-009')).toBeInTheDocument()
    expect(screen.getByText('Mike Brown')).toBeInTheDocument()

    const items = screen.getByRole('table', { name: 'Services and parts' })
    const rows = within(items).getAllByRole('row').slice(1)
    expect(rows.map((row) => row.textContent)).toEqual([
      'ServiceBRKBrake service250.00100.00',
      'PartBF-1Brake fluid1.512.9919.49',
    ])
    expect(screen.getByText('Total: 119.49')).toBeInTheDocument()
    expect(screen.getByText('Outstanding balance: 69.49')).toBeInTheDocument()

    const payments = await screen.findByRole('table', { name: 'Payments' })
    expect(within(payments).getAllByRole('columnheader').map((header) => header.textContent)).toEqual(['Paid at', 'Amount'])
    expect(within(payments).getByText('50.00')).toBeInTheDocument()
    expect(within(payments).getByRole('time')).toHaveAttribute('dateTime', '2026-12-02T15:00:00Z')

    // Read-only: no inputs or action buttons, no notes, no photos, no status actions.
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument()
    expect(screen.getAllByRole('button').map((button) => button.textContent)).toEqual(['Sign out'])
    expect(screen.queryByText(/Diagnostic notes/)).not.toBeInTheDocument()
    expect(screen.queryByText(/warning light/)).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Photos' })).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Status actions' })).not.toBeInTheDocument()
    expect(calls.staffOnly).toEqual([])
    expect(calls.paymentQueries).toEqual(['page=0&size=10'])
  })

  it('pages through the payments and says when the order is settled', async () => {
    const calls = serveOrder({ ...READY_ORDER, status: 'PAID', outstandingBalance: 0 }, (page) => ({
      items: [aCustomerPayment({ id: page + 1, amount: page === 0 ? 100 : 19.49 })],
      total: 11,
    }))
    signInAs('customer')
    const { user } = renderApp('/portal/orders/31')

    expect(await screen.findByText('Nothing is outstanding.')).toBeInTheDocument()
    const firstPage = await screen.findByRole('table', { name: 'Payments' })
    expect(within(firstPage).getByText('100.00')).toBeInTheDocument()
    expect(screen.getByText('Page 1 of 2 (11 payments)')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await within(screen.getByRole('table', { name: 'Payments' })).findByText('19.49')).toBeInTheDocument()
    expect(screen.getByText('Page 2 of 2 (11 payments)')).toBeInTheDocument()
    expect(calls.paymentQueries).toEqual(['page=0&size=10', 'page=1&size=10'])
  })

  it('shows an order without items and payments', async () => {
    serveOrder(aCustomerOrderDetail({ status: 'APPOINTMENT', mechanicName: null }), () => ({ items: [], total: 0 }))
    signInAs('customer')
    renderApp('/portal/orders/31')

    expect(await screen.findByText('No services or parts yet.')).toBeInTheDocument()
    expect(screen.getByText('Not assigned yet')).toBeInTheDocument()
    expect(await screen.findByText('No payments yet.')).toBeInTheDocument()
  })

  it('shows the 403 problem for an order of someone else', async () => {
    server.use(
      http.get('/api/work-orders/:id', () =>
        problem(403, { type: 'urn:car-repair:problem:access-denied', title: 'Forbidden', detail: 'Access is denied' }),
      ),
    )
    signInAs('customer')
    renderApp('/portal/orders/99')

    expect(await screen.findByText('Access is denied')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to my orders' })).toHaveAttribute('href', '/portal/orders')
  })

  it('redirects an administrator and a mechanic to their own start pages', async () => {
    serveEmptyWorkOrderList()
    signInAs('admin')
    const admin = renderApp('/portal/orders/31')
    expect(await screen.findByRole('heading', { name: 'Work orders' })).toBeInTheDocument()
    expect(admin.currentUrl()).toBe('/work-orders')
    admin.unmount()

    signInAs('mechanic')
    const mechanic = renderApp('/portal/orders/31')
    expect(await screen.findByRole('heading', { name: 'My work orders' })).toBeInTheDocument()
    expect(mechanic.currentUrl()).toBe('/mechanic/orders')
  })
})
