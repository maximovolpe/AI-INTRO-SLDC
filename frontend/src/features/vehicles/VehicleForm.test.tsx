import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { aCustomer, aVehicle, pageOf } from '../customers/customerTestData'
import { stubObjectUrls } from './vehicleTestData'
import type { Vehicle, VehicleRequest } from './vehiclesApi'

const ANN = aCustomer({ id: 1, fullName: 'Ann Smith' })
const BOB = aCustomer({ id: 2, fullName: 'Bob Jones', phone: '+3725552222' })

const VALIDATION_PROBLEM = { type: 'urn:car-repair:problem:validation-error', title: 'Validation failed' }

/** The vehicle card's calls for `vehicle` (after a save the form opens the card); the owner is served by id. */
function serveCardOf(vehicle: () => Vehicle) {
  server.use(
    http.get('/api/vehicles/:id', () => HttpResponse.json(vehicle())),
    http.get('/api/customers/:id', ({ params }) => HttpResponse.json(params.id === '2' ? BOB : ANN)),
    http.get('/api/vehicles/:id/work-orders', () => HttpResponse.json(pageOf([], 0, 10, 0))),
    http.get('/api/vehicles/:id/photo', () =>
      problem(404, { type: 'urn:car-repair:problem:not-found', title: 'Not found', detail: 'No photo.' }),
    ),
  )
}

function errorOf(label: string | RegExp): string | null {
  const input = screen.getByLabelText(label)
  const id = input.getAttribute('aria-describedby')
  return id === null ? null : (document.getElementById(id)?.textContent ?? null)
}

beforeEach(() => {
  stubObjectUrls()
})

describe('NewVehiclePage', () => {
  it('shows client-side messages for VIN, year and mileage and sends nothing', async () => {
    let posts = 0
    server.use(
      http.get('/api/customers/1', () => HttpResponse.json(ANN)),
      http.post('/api/vehicles', () => {
        posts += 1
        return HttpResponse.json({}, { status: 500 })
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/vehicles/new?customerId=1')

    expect(await screen.findByText('Owner: Ann Smith')).toBeInTheDocument()
    await user.type(screen.getByLabelText('Make'), 'Toyota')
    await user.type(screen.getByLabelText('Model'), 'Corolla')
    await user.type(screen.getByLabelText('VIN'), 'JTDBR32E3000I0001')
    await user.type(screen.getByLabelText('Model year (optional)'), '1899')
    await user.type(screen.getByLabelText('License plate'), 'ABC-123')
    await user.type(screen.getByLabelText('Mileage (km)'), '-5')
    await user.click(screen.getByRole('button', { name: 'Create vehicle' }))

    expect(screen.getByLabelText('VIN')).toHaveAttribute('aria-invalid', 'true')
    expect(errorOf('VIN')).toBe('A VIN has 17 letters and digits, without I, O and Q.')
    expect(errorOf('Model year (optional)')).toMatch(/^Enter a year from 1900 to \d{4}, or leave it empty\.$/)
    expect(errorOf('Mileage (km)')).toBe('Enter the mileage in whole kilometres, 0 or more.')
    expect(errorOf('Make')).toBeNull()

    await user.clear(screen.getByLabelText('VIN'))
    await user.type(screen.getByLabelText('VIN'), 'short')
    await user.clear(screen.getByLabelText('Mileage (km)'))
    await user.click(screen.getByRole('button', { name: 'Create vehicle' }))
    expect(errorOf('VIN')).toBe('A VIN has 17 letters and digits, without I, O and Q.')
    expect(errorOf('Mileage (km)')).toBe('Enter the mileage.')
    expect(posts).toBe(0)
  })

  it('creates the vehicle for the preset owner and opens its card', async () => {
    let body: unknown
    const created = aVehicle({ id: 9, customerId: 1, make: 'Toyota', model: 'Corolla', vin: 'JTDBR32E300000009', modelYear: 2018 })
    server.use(
      http.post('/api/vehicles', async ({ request }) => {
        body = await request.json()
        return HttpResponse.json(created, { status: 201 })
      }),
    )
    serveCardOf(() => created)
    signInAs('admin')
    const { user } = renderApp('/vehicles/new?customerId=1')

    expect(await screen.findByText('Owner: Ann Smith')).toBeInTheDocument()
    await user.type(screen.getByLabelText('Make'), ' Toyota ')
    await user.type(screen.getByLabelText('Model'), 'Corolla')
    await user.type(screen.getByLabelText('Model year (optional)'), '2018')
    await user.type(screen.getByLabelText('VIN'), ' jtdbr32e300000009 ')
    await user.type(screen.getByLabelText('License plate'), 'ABC-123')
    await user.type(screen.getByLabelText('Mileage (km)'), '120500')
    await user.click(screen.getByRole('button', { name: 'Create vehicle' }))

    expect(await screen.findByRole('heading', { name: 'Toyota Corolla (2018)' })).toBeInTheDocument()
    expect(screen.getByText('Vehicle Toyota Corolla was created.')).toBeInTheDocument()
    expect(body).toEqual({
      customerId: 1,
      make: 'Toyota',
      model: 'Corolla',
      modelYear: 2018,
      vin: 'JTDBR32E300000009',
      licensePlate: 'ABC-123',
      mileage: 120500,
      color: null,
    } satisfies VehicleRequest)
  })

  it('shows the server field errors of a 400 problem and the detail of a duplicate VIN', async () => {
    let calls = 0
    server.use(
      http.get('/api/customers/1', () => HttpResponse.json(ANN)),
      http.post('/api/vehicles', () => {
        calls += 1
        return calls === 1
          ? problem(400, {
              ...VALIDATION_PROBLEM,
              detail: 'The request has invalid fields.',
              errors: [
                { field: 'vin', message: 'must be a valid 17-character VIN' },
                { field: 'modelYear', message: 'must be between 1900 and 2027' },
                { field: 'mileage', message: 'must be greater than or equal to 0' },
              ],
            })
          : problem(409, {
              type: 'urn:car-repair:problem:conflict',
              title: 'Conflict',
              detail: 'A vehicle with VIN JTDBR32E300000009 already exists.',
            })
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/vehicles/new?customerId=1')

    await screen.findByText('Owner: Ann Smith')
    await user.type(screen.getByLabelText('Make'), 'Toyota')
    await user.type(screen.getByLabelText('Model'), 'Corolla')
    await user.type(screen.getByLabelText('Model year (optional)'), '2018')
    await user.type(screen.getByLabelText('VIN'), 'JTDBR32E300000009')
    await user.type(screen.getByLabelText('License plate'), 'ABC-123')
    await user.type(screen.getByLabelText('Mileage (km)'), '100')
    await user.click(screen.getByRole('button', { name: 'Create vehicle' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('The request has invalid fields.')
    expect(screen.getByLabelText('VIN')).toHaveAccessibleDescription('must be a valid 17-character VIN')
    expect(screen.getByLabelText('Model year (optional)')).toHaveAccessibleDescription('must be between 1900 and 2027')
    expect(screen.getByLabelText('Mileage (km)')).toHaveAccessibleDescription('must be greater than or equal to 0')
    expect(screen.getByLabelText('VIN')).toHaveValue('JTDBR32E300000009')

    await user.click(screen.getByRole('button', { name: 'Create vehicle' }))
    expect(await screen.findByText('A vehicle with VIN JTDBR32E300000009 already exists.')).toBeInTheDocument()
    expect(screen.getByLabelText('VIN')).toHaveAttribute('aria-invalid', 'false')
  })

  it('asks for an owner when none is preset and finds one through the search', async () => {
    const searches: string[] = []
    server.use(
      http.get('/api/search', ({ request }) => {
        searches.push(new URL(request.url).search)
        return HttpResponse.json({
          customers: pageOf([{ id: 2, fullName: 'Bob Jones', phone: '+3725552222', email: null }], 0, 10, 1),
          vehicles: pageOf([], 0, 10, 0),
        })
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/vehicles/new')

    expect(await screen.findByText('No owner chosen yet.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Create vehicle' }))
    expect(screen.getByText('Choose the owner.')).toBeInTheDocument()

    await user.type(screen.getByLabelText('Find customer'), 'b')
    await user.click(screen.getByRole('button', { name: 'Search' }))
    expect(screen.getByText('Enter at least 2 characters of a name or phone number.')).toBeInTheDocument()
    expect(searches).toHaveLength(0)

    await user.type(screen.getByLabelText('Find customer'), 'ob{Enter}')
    const results = await screen.findByRole('list', { name: 'Matching customers' })
    expect(within(results).getByText(/Bob Jones, \+3725552222/)).toBeInTheDocument()
    await user.click(within(results).getByRole('button', { name: 'Choose Bob Jones' }))

    expect(screen.getByText('Owner: Bob Jones')).toBeInTheDocument()
    expect(screen.queryByText('Choose the owner.')).not.toBeInTheDocument()
    expect(searches).toEqual(['?q=bob&page=0&size=10'])
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', async (role) => {
    signInAs(role)
    renderApp('/vehicles/new?customerId=1')

    expect(await screen.findByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
  })
})

describe('EditVehiclePage', () => {
  it('transfers the vehicle: the owner selector sends the new customerId and the card shows the new owner', async () => {
    let vehicle = aVehicle({ id: 4, customerId: 1, make: 'Ford', model: 'Focus', modelYear: null, color: 'Red', mileage: 80000 })
    let body: unknown
    serveCardOf(() => vehicle)
    server.use(
      http.get('/api/search', () =>
        HttpResponse.json({
          customers: pageOf([{ id: 2, fullName: 'Bob Jones', phone: '+3725552222', email: null }], 0, 10, 1),
          vehicles: pageOf([], 0, 10, 0),
        }),
      ),
      http.put('/api/vehicles/4', async ({ request }) => {
        body = await request.json()
        vehicle = { ...vehicle, ...(body as VehicleRequest) }
        return HttpResponse.json(vehicle)
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/vehicles/4/edit')

    expect(await screen.findByText('Owner: Ann Smith')).toBeInTheDocument()
    expect(screen.getByLabelText('Make')).toHaveValue('Ford')
    expect(screen.getByLabelText('Model year (optional)')).toHaveValue('')
    expect(screen.getByLabelText('Colour (optional)')).toHaveValue('Red')

    await user.type(screen.getByLabelText('Find customer'), 'Bob')
    await user.click(screen.getByRole('button', { name: 'Search' }))
    await user.click(await screen.findByRole('button', { name: 'Choose Bob Jones' }))
    expect(screen.getByText('Owner: Bob Jones')).toBeInTheDocument()
    expect(
      screen.getByText('Saving moves this vehicle from Ann Smith to Bob Jones. Its existing work orders stay with Ann Smith.'),
    ).toBeInTheDocument()
    await user.clear(screen.getByLabelText('Mileage (km)'))
    await user.type(screen.getByLabelText('Mileage (km)'), '81234')
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText('Vehicle Ford Focus was saved and now belongs to Bob Jones.')).toBeInTheDocument()
    expect(body).toMatchObject({ customerId: 2, mileage: 81234, modelYear: null, color: 'Red' })
    const owner = screen.getByText('Owner', { selector: 'dt' }).nextElementSibling as HTMLElement
    expect(within(owner).getByRole('link', { name: 'Bob Jones' })).toHaveAttribute('href', '/customers/2')
    expect(screen.getByText('81234 km')).toBeInTheDocument()
  })

  it('shows the server problem when the new owner was deleted meanwhile', async () => {
    serveCardOf(() => aVehicle({ id: 4, customerId: 1 }))
    server.use(
      http.get('/api/search', () =>
        HttpResponse.json({
          customers: pageOf([{ id: 2, fullName: 'Bob Jones', phone: '+3725552222', email: null }], 0, 10, 1),
          vehicles: pageOf([], 0, 10, 0),
        }),
      ),
      http.put('/api/vehicles/4', () =>
        problem(409, { type: 'urn:car-repair:problem:conflict', title: 'Conflict', detail: 'Customer 2 is deleted.' }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/vehicles/4/edit')

    await screen.findByText('Owner: Ann Smith')
    await user.type(screen.getByLabelText('Find customer'), 'Bob')
    await user.click(screen.getByRole('button', { name: 'Search' }))
    await user.click(await screen.findByRole('button', { name: 'Choose Bob Jones' }))
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText('Customer 2 is deleted.')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Edit vehicle' })).toBeInTheDocument()
  })

  it('does not offer the form for a deleted vehicle', async () => {
    serveCardOf(() => aVehicle({ id: 4, customerId: 1, make: 'Ford', model: 'Focus', deleted: true, deletedAt: '2026-12-05T10:00:00Z' }))
    signInAs('admin')
    renderApp('/vehicles/4/edit')

    expect(await screen.findByText('Ford Focus was deleted and can no longer be edited.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Make')).not.toBeInTheDocument()
  })

  it('is not available to a mechanic', async () => {
    signInAs('mechanic')
    renderApp('/vehicles/4/edit')

    expect(await screen.findByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
  })
})
