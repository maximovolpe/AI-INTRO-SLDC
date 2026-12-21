import { screen, waitFor, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { aVehicle, pageOf } from '../customers/customerTestData'
import type { OwnerCandidate } from '../vehicles/vehiclesApi'
import { aMechanic, aWorkOrderDetail, serveEmptyWorkOrderList, serveNoWorkflow } from './workOrderTestData'
import type { WorkOrderDetail } from './workOrdersApi'

const ANN: OwnerCandidate = { id: 1, fullName: 'Ann Smith', phone: '+3725551111', email: null }
const ANNA: OwnerCandidate = { id: 3, fullName: 'Anna Lee', phone: '+3725553333', email: null }

const COROLLA = aVehicle({ id: 4, customerId: 1, make: 'Toyota', model: 'Corolla', modelYear: 2018, licensePlate: 'ABC-004' })
const FOCUS = aVehicle({ id: 5, customerId: 1, make: 'Ford', model: 'Focus', modelYear: null, licensePlate: 'XYZ-005' })
const DELETED = aVehicle({ id: 6, customerId: 1, make: 'Fiat', model: 'Panda', licensePlate: 'DEL-006', deleted: true })

const MIKE = aMechanic({ id: 2, fullName: 'Mike Brown' })
const NORA = aMechanic({ id: 3, fullName: 'Nora Fix' })
const RETIRED = aMechanic({ id: 9, fullName: 'Old Timer', active: false })

/** Serves the pickers and records the employee query, the vehicle query and the created order's body. */
function servePickers() {
  const calls = { employees: [] as string[], vehicles: [] as string[], search: [] as string[], created: [] as unknown[] }
  serveNoWorkflow()
  server.use(
    http.get('/api/search', ({ request }) => {
      calls.search.push(new URL(request.url).search)
      return HttpResponse.json({ customers: pageOf([ANN, ANNA], 0, 10, 2), vehicles: pageOf([], 0, 10, 0) })
    }),
    http.get('/api/vehicles', ({ request }) => {
      calls.vehicles.push(new URL(request.url).search)
      return HttpResponse.json(pageOf([COROLLA, FOCUS, DELETED], 0, 100, 3))
    }),
    http.get('/api/employees', ({ request }) => {
      calls.employees.push(new URL(request.url).search)
      // A server that ignored `active=true` must still not get an inactive mechanic into the picker.
      return HttpResponse.json(pageOf([MIKE, NORA, RETIRED], 0, 100, 3))
    }),
    http.post('/api/work-orders', async ({ request }) => {
      calls.created.push(await request.json())
      return HttpResponse.json(aWorkOrderDetail({ id: 31, mechanic: { id: 3, fullName: 'Nora Fix' } }), { status: 201 })
    }),
    // The order page after creation (with its price list).
    http.get('/api/work-orders/31', () => HttpResponse.json(aWorkOrderDetail({ id: 31, mechanic: { id: 3, fullName: 'Nora Fix' } }))),
    http.get('/api/services', () => HttpResponse.json(pageOf([], 0, 100, 0))),
    http.get('/api/parts', () => HttpResponse.json(pageOf([], 0, 100, 0))),
  )
  return calls
}

function optionsOf(label: string): string[] {
  return within(screen.getByLabelText(label))
    .getAllByRole('option')
    .map((option) => option.textContent)
}

describe('NewWorkOrderPage', () => {
  it('creates an appointment for a chosen customer, vehicle and active mechanic and opens it', async () => {
    const calls = servePickers()
    signInAs('admin')
    const { user, currentUrl } = renderApp('/work-orders/new')

    expect(await screen.findByRole('heading', { name: 'New work order' })).toBeInTheDocument()
    expect(screen.getByLabelText('Vehicle')).toBeDisabled()
    await user.type(screen.getByLabelText('Find customer'), 'Ann')
    await user.click(screen.getByRole('button', { name: 'Search' }))
    await user.click(await screen.findByRole('button', { name: 'Choose Ann Smith' }))
    expect(screen.getByText('Customer: Ann Smith, +3725551111')).toBeInTheDocument()

    await screen.findByRole('option', { name: 'Toyota Corolla (2018), ABC-004' })
    expect(optionsOf('Vehicle')).toEqual(['Choose a vehicle', 'Toyota Corolla (2018), ABC-004', 'Ford Focus, XYZ-005'])
    expect(optionsOf('Mechanic')).toEqual(['Unassigned', 'Mike Brown', 'Nora Fix'])

    await user.selectOptions(screen.getByLabelText('Vehicle'), 'Ford Focus, XYZ-005')
    await user.type(screen.getByLabelText('Complaint'), '  Brakes squeak  ')
    await user.selectOptions(screen.getByLabelText('Mechanic'), 'Nora Fix')
    await user.click(screen.getByRole('button', { name: 'Create work order' }))

    expect(await screen.findByRole('heading', { name: 'Work order #31' })).toBeInTheDocument()
    expect(await screen.findByText('Work order #31 was created. Add services and parts below.')).toBeInTheDocument()
    expect(currentUrl()).toBe('/work-orders/31')
    expect(calls.created).toEqual([{ customerId: 1, vehicleId: 5, complaint: 'Brakes squeak', mechanicId: 3 }])
    expect(calls.search).toEqual(['?q=Ann&page=0&size=10'])
    expect(calls.vehicles).toEqual(['?customerId=1&page=0&size=100&sort=id'])
    expect(calls.employees[0]).toBe('?role=MECHANIC&active=true&page=0&size=100&sort=fullName')
  })

  it('lists only active mechanics and only live vehicles of the customer', async () => {
    servePickers()
    signInAs('admin')
    const { user } = renderApp('/work-orders/new')

    await screen.findByRole('option', { name: 'Mike Brown' })
    expect(screen.queryByRole('option', { name: /Old Timer/ })).not.toBeInTheDocument()
    await user.type(screen.getByLabelText('Find customer'), 'Ann{Enter}')
    // The candidates come from the search, which only returns live customers.
    expect(within(await screen.findByRole('list', { name: 'Matching customers' })).getAllByRole('listitem')).toHaveLength(2)
    await user.click(screen.getByRole('button', { name: 'Choose Ann Smith' }))
    await screen.findByRole('option', { name: 'Ford Focus, XYZ-005' })
    expect(screen.queryByRole('option', { name: /Panda/ })).not.toBeInTheDocument()
  })

  it('sends an appointment without complaint and mechanic as nulls', async () => {
    const calls = servePickers()
    signInAs('admin')
    const { user } = renderApp('/work-orders/new')
    await user.type(screen.getByLabelText('Find customer'), 'Ann')
    await user.click(screen.getByRole('button', { name: 'Search' }))
    await user.click(await screen.findByRole('button', { name: 'Choose Ann Smith' }))
    await user.selectOptions(await screen.findByLabelText('Vehicle'), await screen.findByRole('option', { name: 'Toyota Corolla (2018), ABC-004' }))
    await user.click(screen.getByRole('button', { name: 'Create work order' }))

    expect(await screen.findByRole('heading', { name: 'Work order #31' })).toBeInTheDocument()
    expect(calls.created).toEqual([{ customerId: 1, vehicleId: 4, complaint: null, mechanicId: null }])
  })

  it('asks for customer and vehicle on the client and sends nothing', async () => {
    const calls = servePickers()
    signInAs('admin')
    const { user } = renderApp('/work-orders/new')
    await screen.findByRole('option', { name: 'Mike Brown' })

    await user.click(screen.getByRole('button', { name: 'Create work order' }))

    expect(screen.getByText('Choose the customer.')).toBeInTheDocument()
    expect(screen.getByLabelText('Vehicle')).toHaveAccessibleDescription('Choose the vehicle.')
    expect(calls.created).toEqual([])
  })

  it('shows the server problem when the order cannot be created', async () => {
    servePickers()
    server.use(
      http.post('/api/work-orders', () =>
        problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'Vehicle 4 does not belong to customer 1.',
        }),
      ),
    )
    signInAs('admin')
    const { user, currentUrl } = renderApp('/work-orders/new')
    await user.type(screen.getByLabelText('Find customer'), 'Ann')
    await user.click(screen.getByRole('button', { name: 'Search' }))
    await user.click(await screen.findByRole('button', { name: 'Choose Ann Smith' }))
    await user.selectOptions(screen.getByLabelText('Vehicle'), await screen.findByRole('option', { name: 'Toyota Corolla (2018), ABC-004' }))
    await user.click(screen.getByRole('button', { name: 'Create work order' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Vehicle 4 does not belong to customer 1.')
    expect(currentUrl()).toBe('/work-orders/new')
  })

  it('offers to add a vehicle when the customer has none', async () => {
    servePickers()
    server.use(http.get('/api/vehicles', () => HttpResponse.json(pageOf([], 0, 100, 0))))
    signInAs('admin')
    const { user } = renderApp('/work-orders/new')
    await user.type(screen.getByLabelText('Find customer'), 'Ann')
    await user.click(screen.getByRole('button', { name: 'Search' }))
    await user.click(await screen.findByRole('button', { name: 'Choose Ann Smith' }))

    expect(await screen.findByText(/Ann Smith has no vehicles\./)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Add a vehicle' })).toHaveAttribute('href', '/vehicles/new?customerId=1')
  })

  it('is reached from the work order list', async () => {
    serveEmptyWorkOrderList()
    servePickers()
    signInAs('admin')
    const { user } = renderApp('/work-orders')

    await user.click(await screen.findByRole('link', { name: 'New work order' }))
    expect(await screen.findByRole('heading', { name: 'New work order' })).toBeInTheDocument()
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', async (who) => {
    signInAs(who)
    renderApp('/work-orders/new')
    expect(await screen.findByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
  })
})

describe('WorkOrderPage', () => {
  function serveOrder(order: WorkOrderDetail) {
    const puts: unknown[] = []
    serveNoWorkflow()
    server.use(
      http.get('/api/work-orders/:id', () => HttpResponse.json(order)),
      http.get('/api/employees', () => HttpResponse.json(pageOf([MIKE, NORA, RETIRED], 0, 100, 3))),
      http.get('/api/services', () => HttpResponse.json(pageOf([], 0, 100, 0))),
      http.get('/api/parts', () => HttpResponse.json(pageOf([], 0, 100, 0))),
      http.put('/api/work-orders/:id', async ({ request }) => {
        const body = (await request.json()) as { complaint: string | null; mechanicId: number | null }
        puts.push(body)
        return HttpResponse.json({ ...order, complaint: body.complaint, mechanic: body.mechanicId === 2 ? { id: 2, fullName: 'Mike Brown' } : order.mechanic })
      }),
    )
    return puts
  }

  it('shows the order and saves complaint and mechanic', async () => {
    const puts = serveOrder(aWorkOrderDetail({ status: 'WORK_ORDER', mechanic: { id: 3, fullName: 'Nora Fix' }, total: 99.8, outstandingBalance: 99.8 }))
    signInAs('admin')
    const { user } = renderApp('/work-orders/31')

    expect(await screen.findByRole('heading', { name: 'Work order #31' })).toBeInTheDocument()
    expect(await screen.findByRole('link', { name: 'Ann Smith' })).toHaveAttribute('href', '/customers/1')
    expect(screen.getByRole('link', { name: 'Toyota Corolla (2018), ABC-004' })).toHaveAttribute('href', '/vehicles/4')
    expect(screen.getByText('Work order', { selector: '.status-badge' })).toBeInTheDocument()
    await screen.findByRole('option', { name: 'Mike Brown' })
    expect(optionsOf('Mechanic')).toEqual(['Unassigned', 'Mike Brown', 'Nora Fix'])
    expect(screen.getByLabelText('Mechanic')).toHaveValue('3')

    await user.clear(screen.getByLabelText('Complaint'))
    await user.type(screen.getByLabelText('Complaint'), 'Brakes squeak and pull left')
    await user.selectOptions(screen.getByLabelText('Mechanic'), 'Mike Brown')
    await user.click(screen.getByRole('button', { name: 'Save details' }))

    expect(await screen.findByText('The details were saved.')).toBeInTheDocument()
    expect(puts).toEqual([{ complaint: 'Brakes squeak and pull left', mechanicId: 2 }])
    // The details form starts again after a save and loads its mechanic options anew.
    await waitFor(() => {
      expect(screen.getByLabelText('Mechanic')).toHaveValue('2')
    })
  })

  it('gives the details form and the line editor distinct keys before and after a save', async () => {
    // Found by the end-to-end run: both were keyed by a bare version number, so React saw two siblings with key 0.
    const consoleError = vi.spyOn(console, 'error')
    serveOrder(aWorkOrderDetail({ status: 'WORK_ORDER', mechanic: { id: 3, fullName: 'Nora Fix' } }))
    signInAs('admin')
    const { user } = renderApp('/work-orders/31')

    await screen.findByRole('option', { name: 'Mike Brown' })
    await user.selectOptions(screen.getByLabelText('Mechanic'), 'Mike Brown')
    await user.click(screen.getByRole('button', { name: 'Save details' }))
    expect(await screen.findByText('The details were saved.')).toBeInTheDocument()

    const duplicateKeyWarnings = consoleError.mock.calls.filter((call) => String(call[0]).includes('same key'))
    expect(duplicateKeyWarnings).toEqual([])
  })

  it('keeps an assigned mechanic who is no longer active as the current choice only', async () => {
    serveOrder(aWorkOrderDetail({ status: 'IN_PROGRESS', mechanic: { id: 9, fullName: 'Old Timer' } }))
    signInAs('admin')
    renderApp('/work-orders/31')

    await screen.findByRole('option', { name: 'Mike Brown' })
    expect(optionsOf('Mechanic')).toEqual(['Unassigned', 'Old Timer (assigned, no longer active)', 'Mike Brown', 'Nora Fix'])
    expect(screen.getByLabelText('Mechanic')).toHaveValue('9')
  })

  it('requires complaint and mechanic once the order was opened', async () => {
    const puts = serveOrder(aWorkOrderDetail({ status: 'WORK_ORDER', mechanic: { id: 3, fullName: 'Nora Fix' } }))
    signInAs('admin')
    const { user } = renderApp('/work-orders/31')
    await screen.findByRole('option', { name: 'Mike Brown' })

    await user.clear(screen.getByLabelText('Complaint'))
    await user.selectOptions(screen.getByLabelText('Mechanic'), 'Unassigned')
    await user.click(screen.getByRole('button', { name: 'Save details' }))

    expect(screen.getByLabelText('Complaint')).toHaveAccessibleDescription(
      'Required once the work order is opened. An opened work order needs a complaint.',
    )
    expect(screen.getByLabelText('Mechanic')).toHaveAccessibleDescription('An opened work order needs a mechanic.')
    expect(puts).toEqual([])
  })

  it('shows the problem of an unknown order', async () => {
    server.use(
      http.get('/api/work-orders/:id', () =>
        problem(404, { type: 'urn:car-repair:problem:not-found', title: 'Not found', detail: 'Work order 99 was not found.' }),
      ),
    )
    signInAs('admin')
    renderApp('/work-orders/99')

    expect(await screen.findByRole('alert')).toHaveTextContent('Work order 99 was not found.')
    expect(screen.getByRole('link', { name: 'Back to work orders' })).toHaveAttribute('href', '/work-orders')
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', async (who) => {
    signInAs(who)
    renderApp('/work-orders/31')
    expect(await screen.findByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
  })
})
