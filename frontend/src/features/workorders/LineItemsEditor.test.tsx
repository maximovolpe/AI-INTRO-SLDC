import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import type { WorkOrderStatus } from '../../api/types'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { aService } from '../catalog/catalogTestData'
import { pageOf } from '../customers/customerTestData'
import { LineItemsEditor } from './LineItemsEditor'
import { aLineItem, aMechanic, aPartOption, aWorkOrderDetail, serveNoWorkflow } from './workOrderTestData'
import type { WorkOrderDetail } from './workOrdersApi'

const OIL_CHANGE = aService({ id: 1, code: 'OIL', name: 'Oil change', price: 49.9, standardHours: 0.5 })
const BRAKES = aService({ id: 2, code: 'BRK', name: 'Brake service', price: 50, standardHours: 1.5 })
const BRAKE_FLUID = aPartOption({ id: 5, sku: 'BF-1', name: 'Brake fluid', salePrice: 12.99 })

interface Recorded {
  method: string
  path: string
  body: unknown
}

/** Serves the order, the price list and the mechanics; records every line item request. */
function serveOrder(order: WorkOrderDetail): Recorded[] {
  const recorded: Recorded[] = []
  const record = async (request: Request) => {
    const body: unknown = request.method === 'DELETE' ? null : await request.json()
    recorded.push({ method: request.method, path: new URL(request.url).pathname, body })
  }
  serveNoWorkflow()
  server.use(
    http.get('/api/work-orders/:id', () => HttpResponse.json(order)),
    http.get('/api/services', () => HttpResponse.json(pageOf([BRAKES, OIL_CHANGE], 0, 100, 2))),
    http.get('/api/parts', () => HttpResponse.json(pageOf([BRAKE_FLUID], 0, 100, 1))),
    http.get('/api/employees', () => HttpResponse.json(pageOf([aMechanic({ id: 2, fullName: 'Mike Brown' })], 0, 100, 1))),
    http.post('/api/work-orders/:id/line-items', async ({ request }) => {
      await record(request)
      return HttpResponse.json(order, { status: 201 })
    }),
    http.put('/api/work-orders/:id/line-items/:lineId', async ({ request }) => {
      await record(request)
      return HttpResponse.json(order)
    }),
    http.delete('/api/work-orders/:id/line-items/:lineId', async ({ request }) => {
      await record(request)
      return HttpResponse.json(order)
    }),
  )
  return recorded
}

async function openOrder(order: WorkOrderDetail) {
  const recorded = serveOrder(order)
  signInAs('admin')
  const app = renderApp(`/work-orders/${String(order.id)}`)
  await screen.findByRole('option', { name: 'OIL Oil change: 49.90 per job' })
  return { ...app, recorded }
}

function preview(): string | null {
  return screen.getByRole('status', { name: 'Total preview' }).textContent
}

function rowOf(name: string): HTMLElement {
  const cell = within(screen.getByRole('table', { name: 'Line items' })).getByText(name)
  const row = cell.closest('tr')
  if (row === null) throw new Error(`No row for ${name}`)
  return row
}

describe('LineItemsEditor', () => {
  it('updates the live total immediately when lines are added, changed and removed, without calling the server', async () => {
    const { user, recorded } = await openOrder(aWorkOrderDetail())
    expect(screen.getByText('No services or parts yet.')).toBeInTheDocument()
    expect(screen.getByRole('status', { name: 'Total' })).toHaveTextContent('0.00')

    await user.selectOptions(screen.getByLabelText('Service'), 'OIL Oil change: 49.90 per job')
    await user.click(screen.getByRole('button', { name: 'Add service' }))
    expect(preview()).toBe('49.90')
    expect(screen.getByRole('status', { name: 'Saved total' })).toHaveTextContent('0.00')

    const quantity = screen.getByLabelText('Quantity of Oil change')
    await user.clear(quantity)
    await user.type(quantity, '2')
    expect(preview()).toBe('99.80')

    await user.selectOptions(screen.getByLabelText('Part'), 'BF-1 Brake fluid: 12.99')
    await user.click(screen.getByRole('button', { name: 'Add part' }))
    expect(preview()).toBe('112.79')
    const litres = screen.getByLabelText('Quantity of Brake fluid')
    await user.clear(litres)
    await user.type(litres, '1.5')
    // 2 x 49.90 + 1.5 x 12.99 (19.485 -> 19.49, HALF_UP per line)
    expect(preview()).toBe('119.29')
    expect(within(rowOf('Brake fluid')).getByText('19.49')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Remove Oil change' }))
    expect(preview()).toBe('19.49')
    expect(recorded).toEqual([])

    await user.click(screen.getByRole('button', { name: 'Discard changes' }))
    expect(screen.getByRole('status', { name: 'Total' })).toHaveTextContent('0.00')
    expect(screen.getByText('No services or parts yet.')).toBeInTheDocument()
  })

  it('prices a service per job in whole jobs and shows its standard hours as information only', async () => {
    const { user } = await openOrder(aWorkOrderDetail())
    await user.selectOptions(screen.getByLabelText('Service'), 'BRK Brake service: 50.00 per job')
    await user.click(screen.getByRole('button', { name: 'Add service' }))

    const row = rowOf('Brake service')
    expect(within(row).getByText(/Standard hours: 1\.5 \(information only, not billed per hour\)/)).toBeInTheDocument()
    const quantity = screen.getByLabelText('Quantity of Brake service')
    await user.clear(quantity)
    await user.type(quantity, '2')
    // 2 jobs x 50.00, whatever the standard hours
    expect(preview()).toBe('100.00')

    await user.clear(quantity)
    await user.type(quantity, '2.5')
    expect(quantity).toHaveAttribute('aria-invalid', 'true')
    expect(quantity).toHaveAccessibleDescription('Enter a whole number of jobs, 1 or more.')
    expect(within(row).getByText('-')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save changes' })).toBeDisabled()

    await user.clear(quantity)
    await user.type(quantity, '0')
    expect(quantity).toHaveAccessibleDescription('Enter a whole number of jobs, 1 or more.')
  })

  it('accepts a fractional part quantity with up to two decimals', async () => {
    const { user } = await openOrder(aWorkOrderDetail())
    await user.selectOptions(screen.getByLabelText('Part'), 'BF-1 Brake fluid: 12.99')
    await user.click(screen.getByRole('button', { name: 'Add part' }))
    const litres = screen.getByLabelText('Quantity of Brake fluid')

    await user.clear(litres)
    await user.type(litres, '0.25')
    expect(litres).toHaveAttribute('aria-invalid', 'false')
    expect(preview()).toBe('3.25')

    await user.clear(litres)
    await user.type(litres, '1.255')
    expect(litres).toHaveAccessibleDescription('Enter a quantity above 0 with at most 2 decimals.')
    expect(screen.getByRole('button', { name: 'Save changes' })).toBeDisabled()
  })

  it('saves new lines and then shows the server total as the value of record', async () => {
    // The server snapshotted a newer catalogue price (13.00 instead of 12.99), so its total differs from the preview.
    const fromServer = aWorkOrderDetail({
      lineItems: [
        aLineItem({ id: 7, quantity: 2, unitPrice: 49.9, lineTotal: 99.8 }),
        aLineItem({ id: 8, kind: 'PART', serviceId: null, partId: 5, code: 'BF-1', name: 'Brake fluid', quantity: 1.5, unitPrice: 13, lineTotal: 19.5 }),
      ],
      total: 119.3,
    })
    const { user, recorded } = await openOrder(aWorkOrderDetail())
    server.use(
      http.post('/api/work-orders/:id/line-items', async ({ request }) => {
        recorded.push({ method: 'POST', path: new URL(request.url).pathname, body: await request.json() })
        return HttpResponse.json(fromServer, { status: 201 })
      }),
    )

    await user.selectOptions(screen.getByLabelText('Service'), 'OIL Oil change: 49.90 per job')
    await user.click(screen.getByRole('button', { name: 'Add service' }))
    await user.clear(screen.getByLabelText('Quantity of Oil change'))
    await user.type(screen.getByLabelText('Quantity of Oil change'), '2')
    await user.selectOptions(screen.getByLabelText('Part'), 'BF-1 Brake fluid: 12.99')
    await user.click(screen.getByRole('button', { name: 'Add part' }))
    await user.clear(screen.getByLabelText('Quantity of Brake fluid'))
    await user.type(screen.getByLabelText('Quantity of Brake fluid'), '1.5')
    expect(preview()).toBe('119.29')

    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText('Saved. The total is 119.30.')).toBeInTheDocument()
    expect(screen.getByRole('status', { name: 'Total' })).toHaveTextContent('119.30')
    expect(screen.queryByRole('status', { name: 'Total preview' })).not.toBeInTheDocument()
    expect(screen.getByLabelText('Unit price of Brake fluid')).toHaveValue('13.00')
    expect(recorded).toEqual([
      { method: 'POST', path: '/api/work-orders/31/line-items', body: { serviceId: 1, quantity: 2 } },
      { method: 'POST', path: '/api/work-orders/31/line-items', body: { partId: 5, quantity: 1.5 } },
    ])
  })

  it('updates and deletes saved lines and sends an ADMIN price override', async () => {
    const order = aWorkOrderDetail({
      status: 'IN_PROGRESS',
      mechanic: { id: 2, fullName: 'Mike Brown' },
      lineItems: [
        aLineItem({ id: 7, quantity: 2, unitPrice: 49.9, lineTotal: 99.8 }),
        aLineItem({ id: 8, kind: 'PART', serviceId: null, partId: 5, code: 'BF-1', name: 'Brake fluid', quantity: 1.5, unitPrice: 12.99, lineTotal: 19.49 }),
      ],
      total: 119.29,
    })
    const { user, recorded } = await openOrder(order)
    expect(screen.getByRole('status', { name: 'Total' })).toHaveTextContent('119.29')
    expect(screen.getByLabelText('Quantity of Oil change')).toHaveValue('2')

    await user.clear(screen.getByLabelText('Quantity of Oil change'))
    await user.type(screen.getByLabelText('Quantity of Oil change'), '3')
    const price = screen.getByLabelText('Unit price of Oil change')
    await user.clear(price)
    await user.type(price, '45.00')
    expect(preview()).toBe('154.49')
    await user.click(screen.getByRole('button', { name: 'Remove Brake fluid' }))
    expect(preview()).toBe('135.00')
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText('Saved. The total is 119.29.')).toBeInTheDocument()
    expect(recorded).toEqual([
      { method: 'DELETE', path: '/api/work-orders/31/line-items/8', body: null },
      { method: 'PUT', path: '/api/work-orders/31/line-items/7', body: { quantity: 3, unitPrice: 45 } },
    ])
  })

  it('keeps the draft and shows the problem when the server refuses the first change', async () => {
    const { user } = await openOrder(aWorkOrderDetail())
    server.use(
      http.post('/api/work-orders/:id/line-items', () =>
        problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'Service 1 is no longer active.',
        }),
      ),
    )
    await user.selectOptions(screen.getByLabelText('Service'), 'OIL Oil change: 49.90 per job')
    await user.click(screen.getByRole('button', { name: 'Add service' }))
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Service 1 is no longer active.')
    expect(preview()).toBe('49.90')
    expect(screen.getByRole('button', { name: 'Save changes' })).toBeEnabled()
  })

  it('reloads the order and says so when a later change fails after earlier ones were saved', async () => {
    const afterFirst = aWorkOrderDetail({ lineItems: [aLineItem({ id: 7 })], total: 49.9 })
    const { user } = await openOrder(aWorkOrderDetail())
    let posts = 0
    server.use(
      http.post('/api/work-orders/:id/line-items', () => {
        posts += 1
        return posts === 1
          ? HttpResponse.json(afterFirst, { status: 201 })
          : problem(400, {
              type: 'urn:car-repair:problem:validation-error',
              title: 'Validation failed',
              detail: 'The request has invalid fields.',
            })
      }),
      http.get('/api/work-orders/:id', () => HttpResponse.json(afterFirst)),
    )
    await user.selectOptions(screen.getByLabelText('Service'), 'OIL Oil change: 49.90 per job')
    await user.click(screen.getByRole('button', { name: 'Add service' }))
    await user.selectOptions(screen.getByLabelText('Part'), 'BF-1 Brake fluid: 12.99')
    await user.click(screen.getByRole('button', { name: 'Add part' }))
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'The request has invalid fields. The changes before it were saved; the list shows what the server holds now.',
    )
    expect(screen.getByRole('status', { name: 'Total' })).toHaveTextContent('49.90')
    expect(screen.queryByText('Brake fluid')).not.toBeInTheDocument()
  })

  it.each<[WorkOrderStatus, string]>([
    ['READY', 'Ready'],
    ['PAID', 'Paid'],
    ['CLOSED', 'Closed'],
    ['CANCELLED', 'Cancelled'],
  ])('does not let an ADMIN edit items of an order in the frozen status %s', async (status, label) => {
    const order = aWorkOrderDetail({ status, lineItems: [aLineItem({ id: 7, quantity: 2, lineTotal: 99.8 })], total: 99.8 })
    serveOrder(order)
    signInAs('admin')
    renderApp('/work-orders/31')

    expect(
      await screen.findByText(
        `Services and parts are frozen in status ${label}; only a rollback to In progress makes them editable again.`,
      ),
    ).toBeInTheDocument()
    const row = rowOf('Oil change')
    expect(within(row).getByText('2')).toBeInTheDocument()
    expect(within(row).getByText('49.90')).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: 'Quantity of Oil change' })).not.toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: 'Unit price of Oil change' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Remove|Add service|Add part|Save changes/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('combobox', { name: 'Service' })).not.toBeInTheDocument()
    expect(screen.getByRole('status', { name: 'Total' })).toHaveTextContent('99.80')
    // The details are frozen too: no details form after Ready.
    expect(screen.queryByRole('form', { name: 'Order details' })).not.toBeInTheDocument()
  })
})

describe('LineItemsEditor for a mechanic', () => {
  function renderFor(order: WorkOrderDetail) {
    const recorded = serveOrder(order)
    const onSaved = vi.fn()
    const user = userEvent.setup()
    render(<LineItemsEditor order={order} role="MECHANIC" onSaved={onSaved} />)
    return { user, recorded, onSaved }
  }

  it('offers quantities but no price override field, and never sends a price', async () => {
    const order = aWorkOrderDetail({
      status: 'IN_PROGRESS',
      lineItems: [aLineItem({ id: 7, quantity: 1, lineTotal: 49.9 })],
      total: 49.9,
    })
    const { user, recorded, onSaved } = renderFor(order)
    await screen.findByRole('option', { name: 'BF-1 Brake fluid: 12.99' })

    expect(screen.getByLabelText('Quantity of Oil change')).toBeInTheDocument()
    expect(screen.queryByLabelText(/Unit price of/)).not.toBeInTheDocument()
    // The unit price is plain text (and equals the line total here).
    expect(within(rowOf('Oil change')).getAllByText('49.90')).toHaveLength(2)

    await user.selectOptions(screen.getByLabelText('Part'), 'BF-1 Brake fluid: 12.99')
    await user.click(screen.getByRole('button', { name: 'Add part' }))
    expect(screen.queryByLabelText(/Unit price of/)).not.toBeInTheDocument()
    await user.clear(screen.getByLabelText('Quantity of Brake fluid'))
    await user.type(screen.getByLabelText('Quantity of Brake fluid'), '2.5')
    expect(preview()).toBe('82.38')
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    await vi.waitFor(() => {
      expect(onSaved).toHaveBeenCalledWith(order, null)
    })
    expect(recorded).toEqual([{ method: 'POST', path: '/api/work-orders/31/line-items', body: { partId: 5, quantity: 2.5 } }])
  })

  it('shows the items read-only outside In progress and On hold', async () => {
    renderFor(aWorkOrderDetail({ status: 'WORK_ORDER', lineItems: [aLineItem({ id: 7 })], total: 49.9 }))

    expect(
      screen.getByText(
        'Services and parts can be recorded while the work is in progress or on hold; this order is Work order.',
      ),
    ).toBeInTheDocument()
    expect(screen.queryByLabelText('Quantity of Oil change')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Save changes' })).not.toBeInTheDocument()
    // Let the price list request finish before the test ends.
    await screen.findByText(/Standard hours: 0\.5/)
  })
})
