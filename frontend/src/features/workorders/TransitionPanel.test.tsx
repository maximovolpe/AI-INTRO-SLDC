import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import { aMechanic, aWorkOrderDetail } from './workOrderTestData'
import type { AllowedTransition, WorkOrderDetail } from './workOrdersApi'

const BALANCE_BLOCK = 'The outstanding balance must be zero before the work order is marked as paid (it is 40.00).'
const PAYMENT_BLOCK = 'A work order with recorded payments cannot be cancelled; refund (delete) the payments first.'

function allowed(overrides: Partial<AllowedTransition> & Pick<AllowedTransition, 'to' | 'kind'>): AllowedTransition {
  return { requiresReason: false, blockedReason: null, ...overrides }
}

interface Calls {
  allowed: number
  posted: unknown[]
}

/** Serves the order page; `transitions` answers every allowed-transitions request in turn (the last one repeats). */
function serveOrder(order: WorkOrderDetail, transitions: AllowedTransition[][], after?: WorkOrderDetail): Calls {
  const calls: Calls = { allowed: 0, posted: [] }
  server.use(
    http.get('/api/work-orders/:id', () => HttpResponse.json(order)),
    http.get('/api/work-orders/:id/allowed-transitions', () => {
      const answer = transitions[Math.min(calls.allowed, transitions.length - 1)] ?? []
      calls.allowed += 1
      return HttpResponse.json(answer)
    }),
    http.get('/api/work-orders/:id/payments', () => HttpResponse.json(pageOf([], 0, 10, 0))),
    http.get('/api/employees', () => HttpResponse.json(pageOf([aMechanic({ id: 2, fullName: 'Mike Brown' })], 0, 100, 1))),
    http.get('/api/services', () => HttpResponse.json(pageOf([], 0, 100, 0))),
    http.get('/api/parts', () => HttpResponse.json(pageOf([], 0, 100, 0))),
    http.post('/api/work-orders/:id/transitions', async ({ request }) => {
      calls.posted.push(await request.json())
      return HttpResponse.json(after ?? order)
    }),
  )
  return calls
}

function open(order: WorkOrderDetail) {
  signInAs('admin')
  return renderApp(`/work-orders/${String(order.id)}`)
}

function panelLoaded(): Promise<HTMLElement> {
  return screen.findByRole('region', { name: 'Status actions' })
}

function panel(): HTMLElement {
  return screen.getByRole('region', { name: 'Status actions' })
}

async function actionButtons(): Promise<HTMLElement[]> {
  const list = await screen.findByRole('list', { name: 'Possible status changes' })
  return within(list).getAllByRole('button')
}

const MIKE = { id: 2, fullName: 'Mike Brown' }

describe('TransitionPanel', () => {
  it('renders exactly the allowed transitions as buttons', async () => {
    const order = aWorkOrderDetail({ status: 'WORK_ORDER', mechanic: MIKE })
    serveOrder(order, [
      [
        allowed({ to: 'IN_PROGRESS', kind: 'FORWARD' }),
        allowed({ to: 'APPOINTMENT', kind: 'ROLLBACK', requiresReason: true }),
        allowed({ to: 'CANCELLED', kind: 'CANCEL', requiresReason: true }),
      ],
    ])
    open(order)

    const buttons = await actionButtons()
    expect(buttons.map((button) => button.textContent)).toEqual([
      'Move to In progress',
      'Roll back to Appointment',
      'Cancel work order',
    ])
    for (const button of buttons) expect(button).toBeEnabled()
    // Nothing the server did not list is offered.
    expect(within(panel()).queryByRole('button', { name: /Ready|Paid|Closed|On hold/ })).not.toBeInTheDocument()
  })

  it('shows blocked transitions disabled with the reason the server gives', async () => {
    const order = aWorkOrderDetail({ status: 'READY', mechanic: MIKE, total: 100, outstandingBalance: 40 })
    serveOrder(order, [
      [
        allowed({ to: 'PAID', kind: 'FORWARD', blockedReason: BALANCE_BLOCK }),
        allowed({ to: 'IN_PROGRESS', kind: 'ROLLBACK', requiresReason: true }),
      ],
    ])
    open(order)

    await actionButtons()
    const pay = within(panel()).getByRole('button', { name: 'Move to Paid' })
    expect(pay).toBeDisabled()
    expect(pay).toHaveAccessibleDescription(BALANCE_BLOCK)
    expect(within(panel()).getByRole('button', { name: 'Roll back to In progress' })).toBeEnabled()
  })

  it('shows a cancellation blocked by recorded payments', async () => {
    const order = aWorkOrderDetail({ status: 'WORK_ORDER', mechanic: MIKE })
    serveOrder(order, [
      [
        allowed({ to: 'IN_PROGRESS', kind: 'FORWARD' }),
        allowed({ to: 'CANCELLED', kind: 'CANCEL', requiresReason: true, blockedReason: PAYMENT_BLOCK }),
      ],
    ])
    const { user } = open(order)

    await actionButtons()
    const cancel = within(panel()).getByRole('button', { name: 'Cancel work order' })
    expect(cancel).toBeDisabled()
    expect(cancel).toHaveAccessibleDescription(PAYMENT_BLOCK)
    await user.click(cancel)
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()
  })

  it('moves forward without a reason and shows the new status', async () => {
    const order = aWorkOrderDetail({ status: 'WORK_ORDER', mechanic: MIKE })
    const moved = { ...order, status: 'IN_PROGRESS' as const, startedAt: '2026-12-02T08:00:00Z' }
    const calls = serveOrder(
      order,
      [[allowed({ to: 'IN_PROGRESS', kind: 'FORWARD' })], [allowed({ to: 'ON_HOLD', kind: 'HOLD' }), allowed({ to: 'READY', kind: 'FORWARD' })]],
      moved,
    )
    const { user } = open(order)

    await user.click((await actionButtons())[0] as HTMLElement)

    expect(await screen.findByText('The status is now In progress.')).toBeInTheDocument()
    expect(calls.posted).toEqual([{ to: 'IN_PROGRESS' }])
    expect(screen.getByText('In progress', { selector: '.status-badge' })).toBeInTheDocument()
    // The actions are asked for again for the new status.
    expect(await within(await panelLoaded()).findByRole('button', { name: 'Put on hold' })).toBeInTheDocument()
    expect(within(panel()).getByRole('button', { name: 'Move to Ready' })).toBeInTheDocument()
    expect(calls.allowed).toBe(2)
  })

  it('requires a non-empty reason before cancelling', async () => {
    const order = aWorkOrderDetail({ status: 'WORK_ORDER', mechanic: MIKE })
    const cancelled = { ...order, status: 'CANCELLED' as const }
    const calls = serveOrder(order, [[allowed({ to: 'CANCELLED', kind: 'CANCEL', requiresReason: true })], []], cancelled)
    const { user } = open(order)

    await user.click(await within(await screen.findByRole('list', { name: 'Possible status changes' })).findByRole('button', { name: 'Cancel work order' }))
    const dialog = screen.getByRole('alertdialog', { name: 'Cancel work order?' })
    await user.click(within(dialog).getByRole('button', { name: 'Cancel work order' }))
    expect(within(dialog).getByLabelText('Reason')).toHaveAccessibleDescription(
      'Required, at most 1000 characters. Enter a reason; it is stored in the audit log.',
    )
    await user.type(within(dialog).getByLabelText('Reason'), '   ')
    await user.click(within(dialog).getByRole('button', { name: 'Cancel work order' }))
    expect(calls.posted).toEqual([])

    await user.type(within(dialog).getByLabelText('Reason'), 'Customer withdrew  ')
    await user.click(within(dialog).getByRole('button', { name: 'Cancel work order' }))

    expect(await screen.findByText('The status is now Cancelled.')).toBeInTheDocument()
    expect(calls.posted).toEqual([{ to: 'CANCELLED', reason: 'Customer withdrew' }])
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()
    expect(await within(await panelLoaded()).findByText('No status changes are possible from Cancelled.')).toBeInTheDocument()
  })

  it('requires a non-empty reason before a rollback and can be dismissed', async () => {
    const order = aWorkOrderDetail({ status: 'READY', mechanic: MIKE, total: 100, outstandingBalance: 100 })
    const back = { ...order, status: 'IN_PROGRESS' as const }
    const calls = serveOrder(order, [[allowed({ to: 'IN_PROGRESS', kind: 'ROLLBACK', requiresReason: true })]], back)
    const { user } = open(order)

    await user.click(await within(await panelLoaded()).findByRole('button', { name: 'Roll back to In progress' }))
    let dialog = screen.getByRole('alertdialog', { name: 'Roll back to In progress?' })
    await user.click(within(dialog).getByRole('button', { name: 'Back' }))
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()

    await user.click(within(panel()).getByRole('button', { name: 'Roll back to In progress' }))
    dialog = screen.getByRole('alertdialog', { name: 'Roll back to In progress?' })
    await user.click(within(dialog).getByRole('button', { name: 'Roll back to In progress' }))
    expect(within(dialog).getByText('Enter a reason; it is stored in the audit log.')).toBeInTheDocument()
    expect(calls.posted).toEqual([])

    await user.type(within(dialog).getByLabelText('Reason'), 'Forgot the brake pads')
    await user.click(within(dialog).getByRole('button', { name: 'Roll back to In progress' }))

    expect(await screen.findByText('The status is now In progress.')).toBeInTheDocument()
    expect(calls.posted).toEqual([{ to: 'IN_PROGRESS', reason: 'Forgot the brake pads' }])
  })

  it('shows the 409 problem of a refused move and asks for the actions again', async () => {
    const order = aWorkOrderDetail({ status: 'READY', mechanic: MIKE, total: 100, outstandingBalance: 0 })
    const calls = serveOrder(order, [
      [allowed({ to: 'PAID', kind: 'FORWARD' })],
      [allowed({ to: 'PAID', kind: 'FORWARD', blockedReason: BALANCE_BLOCK })],
    ])
    server.use(
      http.post('/api/work-orders/:id/transitions', () =>
        problem(409, { type: 'urn:car-repair:problem:precondition-failed', title: 'Precondition failed', detail: BALANCE_BLOCK }),
      ),
    )
    const { user } = open(order)

    await user.click(await within(await panelLoaded()).findByRole('button', { name: 'Move to Paid' }))

    expect(await within(await panelLoaded()).findByRole('alert')).toHaveTextContent(BALANCE_BLOCK)
    expect(await within(await panelLoaded()).findByRole('button', { name: 'Move to Paid' })).toBeDisabled()
    expect(calls.allowed).toBe(2)
    expect(screen.getByText('Ready', { selector: '.status-badge' })).toBeInTheDocument()
  })

  it('keeps the reason dialog open with the 409 problem', async () => {
    const order = aWorkOrderDetail({ status: 'WORK_ORDER', mechanic: MIKE })
    serveOrder(order, [[allowed({ to: 'CANCELLED', kind: 'CANCEL', requiresReason: true })]])
    server.use(
      http.post('/api/work-orders/:id/transitions', () =>
        problem(409, { type: 'urn:car-repair:problem:precondition-failed', title: 'Precondition failed', detail: PAYMENT_BLOCK }),
      ),
    )
    const { user } = open(order)

    await user.click(await within(await panelLoaded()).findByRole('button', { name: 'Cancel work order' }))
    const dialog = screen.getByRole('alertdialog', { name: 'Cancel work order?' })
    await user.type(within(dialog).getByLabelText('Reason'), 'Customer withdrew')
    await user.click(within(dialog).getByRole('button', { name: 'Cancel work order' }))

    expect(await within(dialog).findByRole('alert')).toHaveTextContent(PAYMENT_BLOCK)
    expect(within(dialog).getByLabelText('Reason')).toHaveValue('Customer withdrew')
  })

  it('shows a failed load of the actions and loads them again on request', async () => {
    const order = aWorkOrderDetail({ status: 'WORK_ORDER', mechanic: MIKE })
    serveOrder(order, [[allowed({ to: 'IN_PROGRESS', kind: 'FORWARD' })]])
    let failed = false
    server.use(
      http.get('/api/work-orders/:id/allowed-transitions', () => {
        if (failed) return HttpResponse.json([allowed({ to: 'IN_PROGRESS', kind: 'FORWARD' })])
        failed = true
        return problem(500, { type: 'urn:car-repair:problem:internal-error', title: 'Internal error', detail: 'Something broke.' })
      }),
    )
    const { user } = open(order)

    expect(await within(await panelLoaded()).findByRole('alert')).toHaveTextContent('Something broke.')
    await user.click(within(panel()).getByRole('button', { name: 'Try again' }))
    expect(await within(await panelLoaded()).findByRole('button', { name: 'Move to In progress' })).toBeEnabled()
  })
})
