import { screen } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { aCustomer, pageOf } from './customerTestData'
import type { CustomerRequest } from './customersApi'

/** The list the form returns to after a save. */
function serveEmptyList() {
  server.use(http.get('/api/customers', () => HttpResponse.json(pageOf([], 0, 20, 0))))
}

describe('NewCustomerPage', () => {
  it('creates a customer and returns to the list with a notice', async () => {
    const bodies: unknown[] = []
    server.use(
      http.post('/api/customers', async ({ request }) => {
        const body = (await request.json()) as CustomerRequest
        bodies.push(body)
        return HttpResponse.json(aCustomer({ id: 5, fullName: body.fullName }), { status: 201 })
      }),
    )
    serveEmptyList()
    signInAs('admin')
    const { user } = renderApp('/customers/new')

    await user.type(await screen.findByLabelText('Full name'), '  Ann Smith ')
    await user.type(screen.getByLabelText('Phone'), '+372 555-1234')
    await user.type(screen.getByLabelText('Email (optional)'), 'ann@example.com')
    await user.click(screen.getByRole('button', { name: 'Create customer' }))

    expect(await screen.findByRole('heading', { name: 'Customers' })).toBeInTheDocument()
    expect(await screen.findByText('Customer Ann Smith was created.')).toHaveAttribute('role', 'status')
    expect(bodies).toEqual([{ fullName: 'Ann Smith', phone: '+372 555-1234', email: 'ann@example.com' }])
  })

  it('shows the server field errors of a 400 problem', async () => {
    server.use(
      http.post('/api/customers', () =>
        problem(400, {
          type: 'urn:car-repair:problem:validation-error',
          title: 'Validation failed',
          detail: 'The request has invalid fields.',
          errors: [
            { field: 'email', message: 'must be a well-formed email address' },
            { field: 'phone', message: 'must be a phone number of 7 to 15 digits, optionally starting with +' },
          ],
        }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/customers/new')

    await user.type(await screen.findByLabelText('Full name'), 'Ann Smith')
    await user.type(screen.getByLabelText('Phone'), '+3725551234')
    await user.type(screen.getByLabelText('Email (optional)'), 'ann@example.com')
    await user.click(screen.getByRole('button', { name: 'Create customer' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('The request has invalid fields.')
    expect(screen.getByLabelText('Email (optional)')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Email (optional)')).toHaveAccessibleDescription('must be a well-formed email address')
    expect(screen.getByLabelText('Phone')).toHaveAccessibleDescription(
      'must be a phone number of 7 to 15 digits, optionally starting with +',
    )
    expect(screen.getByLabelText('Full name')).toHaveAttribute('aria-invalid', 'false')
    // The form stays filled in so the user can correct it.
    expect(screen.getByLabelText('Full name')).toHaveValue('Ann Smith')
    expect(screen.getByRole('button', { name: 'Create customer' })).toBeEnabled()
  })

  it('validates on the client before sending anything', async () => {
    // No POST handler: a request would fail the test.
    signInAs('admin')
    const { user } = renderApp('/customers/new')

    await user.type(await screen.findByLabelText('Phone'), '12')
    await user.type(screen.getByLabelText('Email (optional)'), 'not-an-email')
    await user.click(screen.getByRole('button', { name: 'Create customer' }))

    expect(screen.getByLabelText('Full name')).toHaveAccessibleDescription('Enter the full name.')
    expect(screen.getByLabelText('Phone')).toHaveAccessibleDescription('Enter 7 to 15 digits, optionally starting with +.')
    expect(screen.getByLabelText('Email (optional)')).toHaveAccessibleDescription(
      'Enter a valid email address or leave it empty.',
    )
    expect(screen.getByRole('heading', { name: 'New customer' })).toBeInTheDocument()
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', (role) => {
    signInAs(role)
    renderApp('/customers/new')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Full name')).not.toBeInTheDocument()
  })
})

describe('EditCustomerPage', () => {
  it('loads the customer, saves a full replacement and returns to the list', async () => {
    const bodies: unknown[] = []
    server.use(
      http.get('/api/customers/:id', ({ params }) =>
        HttpResponse.json(aCustomer({ id: Number(params.id), fullName: 'Ann Smith', phone: '+3725551234', email: null })),
      ),
      http.put('/api/customers/:id', async ({ request, params }) => {
        const body = (await request.json()) as CustomerRequest
        bodies.push({ id: params.id, ...body })
        return HttpResponse.json(aCustomer({ id: Number(params.id), fullName: body.fullName }))
      }),
    )
    serveEmptyList()
    signInAs('admin')
    const { user } = renderApp('/customers/3/edit')

    const name = await screen.findByLabelText('Full name')
    expect(name).toHaveValue('Ann Smith')
    expect(screen.getByLabelText('Phone')).toHaveValue('+3725551234')
    expect(screen.getByLabelText('Email (optional)')).toHaveValue('')

    await user.clear(name)
    await user.type(name, 'Ann Brown')
    await user.type(screen.getByLabelText('Email (optional)'), 'ann@example.com')
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByRole('heading', { name: 'Customers' })).toBeInTheDocument()
    expect(await screen.findByText('Customer Ann Brown was saved.')).toHaveAttribute('role', 'status')
    expect(bodies).toEqual([{ id: '3', fullName: 'Ann Brown', phone: '+3725551234', email: 'ann@example.com' }])
  })

  it('shows the conflict when the server refuses the update', async () => {
    server.use(
      http.get('/api/customers/:id', () => HttpResponse.json(aCustomer({ id: 3, fullName: 'Ann Smith' }))),
      http.put('/api/customers/:id', () =>
        problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'The customer has been deleted.',
        }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/customers/3/edit')

    await user.click(await screen.findByRole('button', { name: 'Save changes' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('The customer has been deleted.')
    expect(screen.getByRole('heading', { name: 'Edit customer' })).toBeInTheDocument()
  })

  it('does not offer the form for a deleted customer', async () => {
    server.use(
      http.get('/api/customers/:id', () =>
        HttpResponse.json(
          aCustomer({ id: 3, fullName: 'Ann Smith', deleted: true, deletedAt: '2026-12-10T09:00:00Z' }),
        ),
      ),
    )
    signInAs('admin')
    renderApp('/customers/3/edit')

    expect(await screen.findByRole('alert')).toHaveTextContent('Ann Smith was deleted and can no longer be edited.')
    expect(screen.queryByLabelText('Full name')).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to customers' })).toHaveAttribute('href', '/customers')
  })

  it('shows the problem when the customer does not exist', async () => {
    server.use(
      http.get('/api/customers/:id', () =>
        problem(404, {
          type: 'urn:car-repair:problem:not-found',
          title: 'Not found',
          detail: 'Customer 99 was not found.',
        }),
      ),
    )
    signInAs('admin')
    renderApp('/customers/99/edit')

    expect(await screen.findByRole('alert')).toHaveTextContent('Customer 99 was not found.')
    expect(screen.queryByLabelText('Full name')).not.toBeInTheDocument()
  })

  it('rejects an address that is not a customer id without calling the server', () => {
    signInAs('admin')
    renderApp('/customers/abc/edit')

    expect(screen.getByRole('alert')).toHaveTextContent('The requested item was not found.')
  })

  it('is not available to a mechanic', () => {
    signInAs('mechanic')
    renderApp('/customers/3/edit')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
  })
})
