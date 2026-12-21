import { screen } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import { aService } from './catalogTestData'

/** The list the form returns to after a save. */
function serveEmptyList() {
  server.use(http.get('/api/services', () => HttpResponse.json(pageOf([], 0, 20, 0))))
}

describe('ServiceForm', () => {
  it('creates a service with the correct payload and returns to the list', async () => {
    serveEmptyList()
    const bodies: unknown[] = []
    server.use(
      http.post('/api/services', async ({ request }) => {
        const body = await request.json()
        bodies.push(body)
        return HttpResponse.json(aService({ id: 5, code: 'OIL-CHANGE' }), { status: 201 })
      }),
    )
    signInAs('admin')
    const { user, currentUrl } = renderApp('/services/new')

    expect(await screen.findByLabelText('Price per job')).toHaveAccessibleDescription(
      'Flat price for the whole job, not per hour.',
    )
    expect(screen.getByLabelText('Standard hours (informational)')).toHaveAccessibleDescription(
      'For planning only; it does not change the price.',
    )
    expect(screen.queryByLabelText(/Active/)).not.toBeInTheDocument()

    await user.type(screen.getByLabelText('Code'), ' oil-change ')
    await user.type(screen.getByLabelText('Name'), 'Oil change')
    await user.type(screen.getByLabelText('Price per job'), '49.90')
    await user.type(screen.getByLabelText('Standard hours (informational)'), '0.5')
    await user.click(screen.getByRole('button', { name: 'Create service' }))

    expect(await screen.findByText('Service OIL-CHANGE was created.')).toBeInTheDocument()
    expect(bodies).toEqual([{ code: 'oil-change', name: 'Oil change', price: 49.9, standardHours: 0.5 }])
    expect(currentUrl()).toBe('/services')
  })

  it('validates on the client and sends nothing while a field is invalid', async () => {
    signInAs('admin')
    const { user } = renderApp('/services/new')

    await user.type(await screen.findByLabelText('Code'), 'oil change')
    await user.type(screen.getByLabelText('Price per job'), '49.999')
    await user.type(screen.getByLabelText('Standard hours (informational)'), '0')
    await user.click(screen.getByRole('button', { name: 'Create service' }))

    expect(screen.getByLabelText('Code')).toHaveAccessibleDescription(
      'Unique; stored in capitals, e.g. OIL-CHANGE. Use only letters, digits and . _ / - (no spaces).',
    )
    expect(screen.getByLabelText('Name')).toHaveAccessibleDescription('Enter the name.')
    expect(screen.getByLabelText('Price per job')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Price per job')).toHaveAccessibleDescription(
      /at most two decimals/,
    )
    expect(screen.getByLabelText('Standard hours (informational)')).toHaveAccessibleDescription(
      /Enter hours greater than 0/,
    )
    // No POST handler exists: a request would fail the test.
  })

  it('shows the server field errors of a 400 problem', async () => {
    server.use(
      http.post('/api/services', () =>
        problem(400, {
          type: 'urn:car-repair:problem:validation-failed',
          title: 'Validation failed',
          detail: 'The request has invalid fields.',
          errors: [
            { field: 'price', message: 'numeric value out of bounds (<10 digits>.<2 digits> expected)' },
            { field: 'code', message: 'must contain only letters, digits and . _ / -' },
          ],
        }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/services/new')

    await user.type(await screen.findByLabelText('Code'), 'OIL')
    await user.type(screen.getByLabelText('Name'), 'Oil change')
    await user.type(screen.getByLabelText('Price per job'), '49.90')
    await user.type(screen.getByLabelText('Standard hours (informational)'), '1')
    await user.click(screen.getByRole('button', { name: 'Create service' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('The request has invalid fields.')
    expect(screen.getByLabelText('Price per job')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Price per job')).toHaveAccessibleDescription(
      'Flat price for the whole job, not per hour. numeric value out of bounds (<10 digits>.<2 digits> expected)',
    )
    expect(screen.getByLabelText('Code')).toHaveAccessibleDescription(
      'Unique; stored in capitals, e.g. OIL-CHANGE. must contain only letters, digits and . _ / -',
    )
    expect(screen.getByLabelText('Name')).toHaveAttribute('aria-invalid', 'false')
    expect(screen.getByLabelText('Code')).toHaveValue('OIL')
  })

  it('shows the message of a duplicate code (409)', async () => {
    server.use(
      http.post('/api/services', () =>
        problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'A service with code OIL already exists.',
        }),
      ),
    )
    signInAs('admin')
    const { user, currentUrl } = renderApp('/services/new')

    await user.type(await screen.findByLabelText('Code'), 'oil')
    await user.type(screen.getByLabelText('Name'), 'Oil change')
    await user.type(screen.getByLabelText('Price per job'), '49')
    await user.type(screen.getByLabelText('Standard hours (informational)'), '1')
    await user.click(screen.getByRole('button', { name: 'Create service' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('A service with code OIL already exists.')
    expect(currentUrl()).toBe('/services/new')
  })

  it('edits a service with a full replacement including the active flag', async () => {
    serveEmptyList()
    const bodies: unknown[] = []
    server.use(
      http.get('/api/services/7', () =>
        HttpResponse.json(aService({ id: 7, code: 'BRAKE', name: 'Brake check', price: 120, standardHours: 2 })),
      ),
      http.put('/api/services/7', async ({ request }) => {
        const body = await request.json()
        bodies.push(body)
        return HttpResponse.json(aService({ id: 7, code: 'BRAKE' }))
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/services/7/edit')

    expect(await screen.findByLabelText('Price per job')).toHaveValue('120.00')
    expect(screen.getByLabelText('Standard hours (informational)')).toHaveValue('2.00')
    await user.clear(screen.getByLabelText('Price per job'))
    await user.type(screen.getByLabelText('Price per job'), '135.50')
    await user.click(screen.getByLabelText('Active (can be added to new work orders)'))
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText('Service BRAKE was saved.')).toBeInTheDocument()
    expect(bodies).toEqual([{ code: 'BRAKE', name: 'Brake check', price: 135.5, standardHours: 2, active: false }])
  })

  it('shows the problem of an unknown service', async () => {
    server.use(
      http.get('/api/services/99', () =>
        problem(404, { type: 'urn:car-repair:problem:not-found', title: 'Not found', detail: 'Service 99 was not found.' }),
      ),
    )
    signInAs('admin')
    renderApp('/services/99/edit')

    expect(await screen.findByRole('alert')).toHaveTextContent('Service 99 was not found.')
    expect(screen.getByRole('link', { name: 'Back to services' })).toHaveAttribute('href', '/services')
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', (role) => {
    signInAs(role)
    renderApp('/services/new')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
  })
})
