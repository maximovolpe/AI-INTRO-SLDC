import { screen, waitFor, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import type { WorkOrderStatus } from '../../api/types'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import { aMechanic, aWorkOrderDetail } from './workOrderTestData'
import type { Payment, WorkOrderDetail } from './workOrdersApi'

function aPayment(overrides: Partial<Payment> = {}): Payment {
  const id = overrides.id ?? 1
  return { id, amount: 40, paidAt: `2026-12-0${String((id % 9) + 1)}T10:00:00Z`, recordedBy: 'admin', ...overrides }
}

interface Recorded {
  method: string
  path: string
  search: string
  body: unknown
}

interface Calls {
  lists: string[]
  writes: Recorded[]
}

/**
 * Serves the order page with its payments. `payments` is the full list the server holds; the list handler pages it.
 * Each write answers with `{payment, order: next}`.
 */
function serveOrder(order: WorkOrderDetail, payments: Payment[], next: WorkOrderDetail = order): Calls {
  const calls: Calls = { lists: [], writes: [] }
  const record = async (request: Request) => {
    const url = new URL(request.url)
    const body: unknown = request.method === 'DELETE' ? null : await request.json()
    calls.writes.push({ method: request.method, path: url.pathname, search: url.search, body })
  }
  server.use(
    http.get('/api/work-orders/:id', () => HttpResponse.json(order)),
    http.get('/api/work-orders/:id/allowed-transitions', () => HttpResponse.json([])),
    http.get('/api/work-orders/:id/payments', ({ request }) => {
      const url = new URL(request.url)
      calls.lists.push(url.search)
      const page = Number(url.searchParams.get('page'))
      const size = Number(url.searchParams.get('size'))
      return HttpResponse.json(pageOf(payments.slice(page * size, page * size + size), page, size, payments.length))
    }),
    http.get('/api/employees', () => HttpResponse.json(pageOf([aMechanic({ id: 2, fullName: 'Mike Brown' })], 0, 100, 1))),
    http.get('/api/services', () => HttpResponse.json(pageOf([], 0, 100, 0))),
    http.get('/api/parts', () => HttpResponse.json(pageOf([], 0, 100, 0))),
    http.post('/api/work-orders/:id/payments', async ({ request }) => {
      await record(request)
      const { amount } = (calls.writes.at(-1)?.body ?? {}) as { amount: number }
      return HttpResponse.json({ payment: aPayment({ id: 99, amount }), order: next }, { status: 201 })
    }),
    http.put('/api/work-orders/:id/payments/:paymentId', async ({ request, params }) => {
      await record(request)
      const { amount } = (calls.writes.at(-1)?.body ?? {}) as { amount: number }
      return HttpResponse.json({ payment: aPayment({ id: Number(params.paymentId), amount }), order: next })
    }),
    http.delete('/api/work-orders/:id/payments/:paymentId', async ({ request, params }) => {
      await record(request)
      return HttpResponse.json({ payment: aPayment({ id: Number(params.paymentId) }), order: next })
    }),
  )
  return calls
}

function open(order: WorkOrderDetail) {
  signInAs('admin')
  return renderApp(`/work-orders/${String(order.id)}`)
}

async function panel(): Promise<HTMLElement> {
  return screen.findByRole('region', { name: 'Payments' })
}

function rowsOf(region: HTMLElement): string[] {
  return within(region)
    .getAllByRole('row')
    .slice(1)
    .map((row) => within(row).getAllByRole('cell').map((cell) => cell.textContent).slice(1, 3).join(' '))
}

const MIKE = { id: 2, fullName: 'Mike Brown' }

function readyOrder(total: number, outstandingBalance: number, status: WorkOrderStatus = 'READY'): WorkOrderDetail {
  return aWorkOrderDetail({ status, mechanic: MIKE, total, outstandingBalance })
}

describe('PaymentsPanel', () => {
  it('pages through the paginated payment list', async () => {
    const payments = Array.from({ length: 12 }, (_, index) => aPayment({ id: index + 1, amount: index + 1 }))
    const calls = serveOrder(readyOrder(500, 422), payments)
    const { user } = open(readyOrder(500, 422))

    const region = await panel()
    await within(region).findByText('1.00')
    expect(within(region).getAllByRole('row')).toHaveLength(11)
    const pagination = within(region).getByRole('navigation', { name: 'Pagination' })
    expect(pagination).toHaveTextContent('Page 1 of 2 (12 payments)')

    await user.click(within(pagination).getByRole('button', { name: 'Next' }))
    expect(await within(region).findByText('11.00')).toBeInTheDocument()
    expect(rowsOf(region)).toEqual(['11.00 admin', '12.00 admin'])
    expect(within(region).getByRole('button', { name: 'Next' })).toBeDisabled()

    await user.click(within(region).getByRole('button', { name: 'Previous' }))
    expect(await within(region).findByText('1.00')).toBeInTheDocument()
    expect(calls.lists).toEqual(['?page=0&size=10', '?page=1&size=10', '?page=0&size=10'])
  })

  it('shows the remaining balance and records a payment that fits it', async () => {
    const order = readyOrder(100, 60)
    const paid = readyOrder(100, 0)
    const calls = serveOrder(order, [aPayment({ id: 1, amount: 40 })], paid)
    const { user } = open(order)

    const region = await panel()
    expect(within(region).getByText('Remaining balance: 60.00')).toBeInTheDocument()
    expect(within(region).getByText('Total of the order: 100.00')).toBeInTheDocument()
    await user.type(within(region).getByLabelText('Amount'), '60')
    await user.click(within(region).getByRole('button', { name: 'Record payment' }))

    expect(await within(region).findByText('A payment of 60.00 was recorded. Nothing is outstanding.')).toBeInTheDocument()
    expect(calls.writes).toEqual([{ method: 'POST', path: '/api/work-orders/31/payments', search: '', body: { amount: 60 } }])
    // The order's balance follows the server's answer, and the list was asked for again.
    expect(within(region).getByText('Nothing is outstanding.')).toBeInTheDocument()
    expect(within(region).getByRole('button', { name: 'Record payment' })).toBeDisabled()
    expect(within(region).getByLabelText('Amount')).toHaveValue('')
    await waitFor(() => {
      expect(calls.lists).toHaveLength(2)
    })
  })

  it('blocks an overpayment and malformed amounts on the client', async () => {
    const order = readyOrder(100, 60)
    const calls = serveOrder(order, [aPayment({ id: 1, amount: 40 })])
    const { user } = open(order)

    const region = await panel()
    const amount = within(region).getByLabelText('Amount')
    await user.type(amount, '60.01')
    await user.click(within(region).getByRole('button', { name: 'Record payment' }))
    expect(amount).toHaveAccessibleDescription(
      'At most the outstanding balance (60.00). The amount exceeds the outstanding balance of 60.00.',
    )
    expect(amount).toHaveAttribute('aria-invalid', 'true')

    for (const text of ['0', '-5', '10.555', 'abc', '1e3']) {
      await user.clear(amount)
      await user.type(amount, text)
      await user.click(within(region).getByRole('button', { name: 'Record payment' }))
      expect(amount).toHaveAccessibleDescription(
        'At most the outstanding balance (60.00). Enter an amount above 0 with at most two decimals, for example 40.00.',
      )
    }
    expect(calls.writes).toEqual([])
  })

  it('shows the 409 problem when the server refuses the payment', async () => {
    const order = readyOrder(100, 60)
    serveOrder(order, [])
    server.use(
      http.post('/api/work-orders/:id/payments', () =>
        problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'A payment of 60.00 exceeds the outstanding balance of 40.00.',
        }),
      ),
    )
    const { user } = open(order)

    const region = await panel()
    await user.type(within(region).getByLabelText('Amount'), '60')
    await user.click(within(region).getByRole('button', { name: 'Record payment' }))

    expect(await within(region).findByRole('alert')).toHaveTextContent('A payment of 60.00 exceeds the outstanding balance of 40.00.')
    expect(within(region).getByLabelText('Amount')).toHaveValue('60')
  })

  it('lowers a payment of an overpaid order but does not raise it beyond the total', async () => {
    const order = readyOrder(60, -40)
    const lowered = readyOrder(60, -30)
    const calls = serveOrder(order, [aPayment({ id: 5, amount: 100 })], lowered)
    const { user } = open(order)

    const region = await panel()
    expect(
      within(region).getByText('Overpaid by 40.00. Lower or delete a payment before the order can be marked as paid.'),
    ).toBeInTheDocument()
    expect(within(region).getByRole('button', { name: 'Record payment' })).toBeDisabled()

    await user.click(await within(region).findByRole('button', { name: 'Change payment 5' }))
    const input = within(region).getByLabelText('New amount of payment 5')
    expect(input).toHaveValue('100.00')
    await user.clear(input)
    await user.type(input, '100.01')
    await user.click(within(region).getByRole('button', { name: 'Save amount' }))
    expect(input).toHaveAccessibleDescription('The amount may be at most 100.00.')
    expect(calls.writes).toEqual([])

    await user.clear(input)
    await user.type(input, '90')
    await user.click(within(region).getByRole('button', { name: 'Save amount' }))

    expect(await within(region).findByText(/The payment was changed to 90\.00\. Overpaid by 30\.00\./)).toBeInTheDocument()
    expect(calls.writes).toEqual([{ method: 'PUT', path: '/api/work-orders/31/payments/5', search: '', body: { amount: 90 } }])
    expect(within(region).queryByLabelText('New amount of payment 5')).not.toBeInTheDocument()
  })

  it('raises a payment up to the total minus the other payments', async () => {
    const order = readyOrder(100, 20)
    const calls = serveOrder(order, [aPayment({ id: 5, amount: 50 }), aPayment({ id: 6, amount: 30 })], readyOrder(100, 0))
    const { user } = open(order)

    const region = await panel()
    await user.click(await within(region).findByRole('button', { name: 'Change payment 5' }))
    const input = within(region).getByLabelText('New amount of payment 5')
    await user.clear(input)
    await user.type(input, '70.01')
    await user.click(within(region).getByRole('button', { name: 'Save amount' }))
    expect(input).toHaveAccessibleDescription('The amount may be at most 70.00.')

    await user.clear(input)
    await user.type(input, '70')
    await user.click(within(region).getByRole('button', { name: 'Save amount' }))
    expect(await within(region).findByText('The payment was changed to 70.00. Nothing is outstanding.')).toBeInTheDocument()
    expect(calls.writes.map((write) => write.body)).toEqual([{ amount: 70 }])
  })

  it('deletes a payment only with a reason', async () => {
    const order = readyOrder(60, -40)
    const calls = serveOrder(order, [aPayment({ id: 5, amount: 100 })], readyOrder(60, 60))
    const { user } = open(order)

    const region = await panel()
    await user.click(await within(region).findByRole('button', { name: 'Delete payment 5' }))
    const dialog = within(region).getByRole('alertdialog', { name: 'Delete payment?' })
    await user.click(within(dialog).getByRole('button', { name: 'Delete payment' }))
    expect(within(dialog).getByLabelText('Reason')).toHaveAccessibleDescription(
      'Required, at most 1000 characters. Enter a reason; it is stored in the audit log.',
    )
    expect(calls.writes).toEqual([])

    await user.type(within(dialog).getByLabelText('Reason'), 'Refunded in cash')
    await user.click(within(dialog).getByRole('button', { name: 'Delete payment' }))

    expect(await within(region).findByText('The payment of 100.00 was deleted. Remaining balance: 60.00')).toBeInTheDocument()
    expect(calls.writes).toEqual([
      { method: 'DELETE', path: '/api/work-orders/31/payments/5', search: '?reason=Refunded+in+cash', body: null },
    ])
    expect(within(region).queryByRole('alertdialog')).not.toBeInTheDocument()
  })

  it('keeps the delete dialog open with the server problem', async () => {
    const order = readyOrder(60, 0)
    serveOrder(order, [aPayment({ id: 5, amount: 60 })])
    server.use(
      http.delete('/api/work-orders/:id/payments/:paymentId', () =>
        problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'Payments can only be changed while the work order is Ready; it is Paid.',
        }),
      ),
    )
    const { user } = open(order)

    const region = await panel()
    await user.click(await within(region).findByRole('button', { name: 'Delete payment 5' }))
    const dialog = within(region).getByRole('alertdialog', { name: 'Delete payment?' })
    await user.type(within(dialog).getByLabelText('Reason'), 'Refunded')
    await user.click(within(dialog).getByRole('button', { name: 'Delete payment' }))

    expect(await within(dialog).findByRole('alert')).toHaveTextContent('it is Paid.')
  })

  it.each<WorkOrderStatus>(['IN_PROGRESS', 'PAID', 'CLOSED'])('lists payments read-only in status %s', async (status) => {
    const order = readyOrder(100, 0, status)
    serveOrder(order, [aPayment({ id: 5, amount: 100 })])
    open(order)

    const region = await panel()
    expect(await within(region).findByText('100.00')).toBeInTheDocument()
    expect(within(region).getByText('Payments can be recorded, changed or deleted only while the order is Ready.')).toBeInTheDocument()
    expect(within(region).queryByRole('form', { name: 'Record payment' })).not.toBeInTheDocument()
    expect(within(region).queryByRole('button', { name: /Change|Delete/ })).not.toBeInTheDocument()
  })

  it('shows an empty list and a failed load with a retry', async () => {
    const order = readyOrder(100, 100)
    serveOrder(order, [])
    let failed = false
    server.use(
      http.get('/api/work-orders/:id/payments', () => {
        if (failed) return HttpResponse.json(pageOf([], 0, 10, 0))
        failed = true
        return problem(500, { type: 'urn:car-repair:problem:internal-error', title: 'Internal error', detail: 'Something broke.' })
      }),
    )
    const { user } = open(order)

    const region = await panel()
    expect(await within(region).findByRole('alert')).toHaveTextContent('Something broke.')
    await user.click(within(region).getByRole('button', { name: 'Try again' }))
    expect(await within(region).findByText('No payments yet.')).toBeInTheDocument()
  })
})
