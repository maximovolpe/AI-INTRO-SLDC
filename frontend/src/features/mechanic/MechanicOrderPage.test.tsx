import { screen, waitFor, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { readMultipart, type ReceivedPart } from '../../test/multipartFetch'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { aService } from '../catalog/catalogTestData'
import { serveEmptyCustomerOrders } from '../customer/portalTestData'
import { pageOf } from '../customers/customerTestData'
import { aPngFile, stubObjectUrls } from '../vehicles/vehicleTestData'
import { aLineItem, aPartOption, aWorkOrderDetail, serveEmptyWorkOrderList } from '../workorders/workOrderTestData'
import type { AllowedTransition, WorkOrderDetail } from '../workorders/workOrdersApi'
import type { WorkOrderPhoto } from './mechanicApi'

const OIL_CHANGE = aService({ id: 1, code: 'OIL', name: 'Oil change', price: 49.9, standardHours: 0.5 })

function allowed(to: AllowedTransition['to'], kind: AllowedTransition['kind']): AllowedTransition {
  return { to, kind, requiresReason: false, blockedReason: null }
}

function aPhoto(overrides: Partial<WorkOrderPhoto> = {}): WorkOrderPhoto {
  const id = overrides.id ?? 1
  return { id, contentType: 'image/png', uploadedAt: '2026-12-02T10:00:00Z', uploadedBy: 'mike', ...overrides }
}

/** An order assigned to the `mechanic` test login (employee 2), in progress with one service line. */
function assignedOrder(overrides: Partial<WorkOrderDetail> = {}): WorkOrderDetail {
  return aWorkOrderDetail({
    status: 'IN_PROGRESS',
    mechanic: { id: 2, fullName: 'Mike Brown' },
    lineItems: [aLineItem({ id: 8, unitPrice: 49.9, lineTotal: 49.9 })],
    total: 49.9,
    startedAt: '2026-12-01T10:00:00Z',
    ...overrides,
  })
}

interface Calls {
  transitions: unknown[]
  notes: unknown[]
  uploads: ReceivedPart[][]
  photoLists: number
  payments: number
}

interface ServeOptions {
  transitions?: AllowedTransition[]
  afterTransition?: WorkOrderDetail
  photos?: WorkOrderPhoto[][]
}

/**
 * Serves the mechanic's order page. Payment requests are answered with the 403 the server gives a mechanic and counted,
 * so a test can prove the page never asks for them.
 */
function serveOrder(order: WorkOrderDetail, options: ServeOptions = {}): Calls {
  const calls: Calls = { transitions: [], notes: [], uploads: [], photoLists: 0, payments: 0 }
  const photoPages = options.photos ?? [[]]
  server.use(
    http.get('/api/work-orders/:id', () => HttpResponse.json(order)),
    http.get('/api/work-orders/:id/allowed-transitions', () => HttpResponse.json(options.transitions ?? [])),
    http.post('/api/work-orders/:id/transitions', async ({ request }) => {
      calls.transitions.push(await request.json())
      return HttpResponse.json(options.afterTransition ?? order)
    }),
    http.get('/api/work-orders/:id/payments', () => {
      calls.payments += 1
      return problem(403, { type: 'urn:car-repair:problem:access-denied', title: 'Forbidden', detail: 'Access is denied' })
    }),
    http.get('/api/services', () => HttpResponse.json(pageOf([OIL_CHANGE], 0, 100, 1))),
    http.get('/api/parts', () => HttpResponse.json(pageOf([aPartOption({ id: 5, name: 'Brake fluid' })], 0, 100, 1))),
    http.put('/api/work-orders/:id/diagnostic-notes', async ({ request }) => {
      const body = (await request.json()) as { notes: string | null }
      calls.notes.push(body)
      return HttpResponse.json({ ...order, diagnosticNotes: body.notes })
    }),
    http.get('/api/work-orders/:id/photos', () => {
      const content = photoPages[Math.min(calls.photoLists, photoPages.length - 1)] ?? []
      calls.photoLists += 1
      return HttpResponse.json(pageOf(content, 0, 6, content.length))
    }),
    http.post('/api/work-orders/:id/photos', async ({ request }) => {
      calls.uploads.push(await readMultipart(request))
      return HttpResponse.json(aPhoto({ id: 99 }), { status: 201 })
    }),
    http.get('/api/work-orders/:id/photos/:photoId', () =>
      HttpResponse.arrayBuffer(new Uint8Array([0x89, 0x50, 0x4e, 0x47]).buffer, { headers: { 'Content-Type': 'image/png' } }),
    ),
  )
  return calls
}

async function openAsMechanic(order: WorkOrderDetail) {
  signInAs('mechanic')
  const app = renderApp(`/mechanic/orders/${String(order.id)}`)
  await screen.findByRole('heading', { name: `Work order #${String(order.id)}` })
  await screen.findByRole('region', { name: 'Diagnostic notes' })
  return app
}

async function actionLabels(): Promise<string[]> {
  const list = await screen.findByRole('list', { name: 'Possible status changes' })
  return within(list)
    .getAllByRole('button')
    .map((button) => button.textContent)
}

beforeEach(() => {
  stubObjectUrls()
})

describe('MechanicOrderPage', () => {
  it('shows the mechanic only the allowed actions and no payments, price or customer editing', async () => {
    const calls = serveOrder(assignedOrder(), { transitions: [allowed('ON_HOLD', 'HOLD'), allowed('READY', 'FORWARD')] })
    await openAsMechanic(assignedOrder())

    expect(await actionLabels()).toEqual(['Put on hold', 'Move to Ready'])
    // Line items: quantities may change, prices are shown as text only.
    expect(await screen.findByRole('textbox', { name: 'Quantity of Oil change' })).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: 'Unit price of Oil change' })).not.toBeInTheDocument()
    // No payments, balance or recording.
    expect(screen.queryByRole('region', { name: 'Payments' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Record payment' })).not.toBeInTheDocument()
    expect(screen.queryByText(/Outstanding balance/)).not.toBeInTheDocument()
    expect(calls.payments).toBe(0)
    // Customer, vehicle and complaint are read-only text without links to the admin cards.
    expect(screen.getByText('Ann Smith')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Ann Smith' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: /Toyota Corolla/ })).not.toBeInTheDocument()
    expect(screen.getByText('Brakes squeak')).toBeInTheDocument()
    expect(screen.queryByRole('form', { name: 'Order details' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Save details' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Audit log of this order' })).not.toBeInTheDocument()
  })

  it('starts the work with a move the server lists and then lets the mechanic edit the items', async () => {
    const waiting = assignedOrder({ status: 'WORK_ORDER', startedAt: null })
    const calls = serveOrder(waiting, {
      transitions: [allowed('IN_PROGRESS', 'FORWARD')],
      afterTransition: assignedOrder(),
    })
    const { user } = await openAsMechanic(waiting)

    expect(await actionLabels()).toEqual(['Move to In progress'])
    expect(
      await screen.findByText('Services and parts can be recorded while the work is in progress or on hold; this order is Work order.'),
    ).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add service' })).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Move to In progress' }))

    expect(await screen.findByText('The status is now In progress.')).toBeInTheDocument()
    expect(calls.transitions).toEqual([{ to: 'IN_PROGRESS' }])
    expect(await screen.findByRole('button', { name: 'Add service' })).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: 'Unit price of Oil change' })).not.toBeInTheDocument()
  })

  it('saves the diagnostic notes trimmed and clears them with an empty text', async () => {
    const calls = serveOrder(assignedOrder())
    const { user } = await openAsMechanic(assignedOrder())

    const notes = screen.getByRole('textbox', { name: 'Notes' })
    expect(screen.getByRole('button', { name: 'Save notes' })).toBeDisabled()
    await user.type(notes, '  Front pads worn to 2 mm  ')
    await user.click(screen.getByRole('button', { name: 'Save notes' }))

    expect(await screen.findByText('The notes were saved.')).toBeInTheDocument()
    expect(calls.notes).toEqual([{ notes: 'Front pads worn to 2 mm' }])
    expect(screen.getByRole('textbox', { name: 'Notes' })).toHaveValue('Front pads worn to 2 mm')
    expect(screen.getByRole('button', { name: 'Save notes' })).toBeDisabled()

    await user.clear(screen.getByRole('textbox', { name: 'Notes' }))
    await user.click(screen.getByRole('button', { name: 'Save notes' }))
    await waitFor(() => {
      expect(calls.notes).toEqual([{ notes: 'Front pads worn to 2 mm' }, { notes: null }])
    })
  })

  it('blocks notes over 4000 characters on the client and shows the problem of a refused save', async () => {
    const calls = serveOrder(assignedOrder())
    const { user } = await openAsMechanic(assignedOrder())
    const notes = screen.getByRole('textbox', { name: 'Notes' })

    await user.click(notes)
    await user.paste('x'.repeat(4001))
    await user.click(screen.getByRole('button', { name: 'Save notes' }))

    expect(notes).toHaveAttribute('aria-invalid', 'true')
    expect(notes).toHaveAccessibleDescription(
      'Visible to staff only, never to the customer. At most 4000 characters; leave empty to clear. The notes may hold at most 4000 characters.',
    )
    expect(calls.notes).toHaveLength(0)

    server.use(
      http.put('/api/work-orders/:id/diagnostic-notes', () =>
        problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'Diagnostic notes cannot be changed while the work order is CLOSED.',
        }),
      ),
    )
    await user.clear(notes)
    await user.type(notes, 'Checked')
    await user.click(screen.getByRole('button', { name: 'Save notes' }))

    expect(await screen.findByText('Diagnostic notes cannot be changed while the work order is CLOSED.')).toBeInTheDocument()
    expect(notes).toHaveValue('Checked')
  })

  it('uploads a photo as multipart and shows it in the list', async () => {
    const calls = serveOrder(assignedOrder(), { photos: [[], [aPhoto({ id: 99 })]] })
    const { user } = await openAsMechanic(assignedOrder())

    expect(await screen.findByText('No photos yet.')).toBeInTheDocument()
    await user.upload(screen.getByLabelText(/^Photo \(PNG, JPEG or WebP/), aPngFile('brake-disc.png', 2048))
    await user.click(screen.getByRole('button', { name: 'Upload photo' }))

    expect(await screen.findByText('Photo uploaded.')).toBeInTheDocument()
    expect(calls.uploads).toEqual([[{ name: 'file', fileName: 'brake-disc.png', contentType: 'image/png', size: 2048 }]])
    expect(await screen.findByRole('img', { name: 'Photo 99 uploaded by mike' })).toHaveAttribute('src', 'blob:photo-1')
    expect(calls.photoLists).toBe(2)
  })

  it('rejects a photo over 5 MB on the client and shows a refused upload', async () => {
    const calls = serveOrder(assignedOrder())
    const { user } = await openAsMechanic(assignedOrder())
    const input = screen.getByLabelText(/^Photo \(PNG, JPEG or WebP, at most 5 MB\)/)

    await user.upload(input, aPngFile('huge.png', 5 * 1024 * 1024 + 1))
    expect(await screen.findByText('The file is larger than 5 MB. Choose a smaller photo.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Upload photo' })).toBeDisabled()
    expect(calls.uploads).toHaveLength(0)

    server.use(
      http.post('/api/work-orders/:id/photos', () =>
        problem(400, {
          type: 'urn:car-repair:problem:validation-error',
          title: 'Bad Request',
          detail: 'The request has invalid fields.',
          errors: [{ field: 'file', message: 'must be a PNG, JPEG or WebP image' }],
        }),
      ),
    )
    await user.upload(input, aPngFile('fake.png', 64))
    await user.click(screen.getByRole('button', { name: 'Upload photo' }))
    expect(await screen.findByText('The request has invalid fields.')).toBeInTheDocument()
  })

  it('shows notes and photos read-only once the order is closed', async () => {
    const closed = assignedOrder({ status: 'CLOSED', diagnosticNotes: 'Pads replaced' })
    serveOrder(closed, { photos: [[aPhoto({ id: 3 })]] })
    await openAsMechanic(closed)

    expect(screen.getByText('Pads replaced')).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: 'Notes' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Upload photo' })).not.toBeInTheDocument()
    expect(await screen.findByRole('img', { name: 'Photo 3 uploaded by mike' })).toBeInTheDocument()
    expect(screen.getByText('No status changes are possible from Closed.')).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: 'Quantity of Oil change' })).not.toBeInTheDocument()
  })

  it('shows the 403 problem for an order that is not assigned to the mechanic', async () => {
    server.use(
      http.get('/api/work-orders/:id', () =>
        problem(403, { type: 'urn:car-repair:problem:access-denied', title: 'Forbidden', detail: 'Access is denied' }),
      ),
    )
    signInAs('mechanic')
    renderApp('/mechanic/orders/77')

    expect(await screen.findByText('Access is denied')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to my work orders' })).toHaveAttribute('href', '/mechanic/orders')
  })

  it('redirects an administrator to their own start page', async () => {
    serveEmptyWorkOrderList()
    signInAs('admin')
    const { currentUrl } = renderApp('/mechanic/orders/31')

    expect(await screen.findByRole('heading', { name: 'Work orders' })).toBeInTheDocument()
    expect(currentUrl()).toBe('/work-orders')
  })

  it('redirects a customer to their own start page', async () => {
    serveEmptyCustomerOrders()
    signInAs('customer')
    const { currentUrl } = renderApp('/mechanic/orders/31')

    expect(await screen.findByRole('heading', { name: 'My orders' })).toBeInTheDocument()
    expect(currentUrl()).toBe('/portal/orders')
  })
})
