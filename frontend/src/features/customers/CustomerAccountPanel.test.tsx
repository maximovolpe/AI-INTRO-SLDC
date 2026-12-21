import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { aCustomer, pageOf } from './customerTestData'
import type { Customer } from './customersApi'

/** Serves the card of customer 1 (no vehicles, no visits) and records the login calls. */
function serveCard(customer: Customer) {
  const calls = { posts: [] as unknown[], puts: [] as unknown[] }
  server.use(
    http.get('/api/customers/1', () => HttpResponse.json(customer)),
    http.get('/api/vehicles', () => HttpResponse.json(pageOf([], 0, 100, 0))),
    http.get('/api/customers/1/work-orders', () => HttpResponse.json(pageOf([], 0, 10, 0))),
    http.post('/api/customers/1/account', async ({ request }) => {
      calls.posts.push(await request.json())
      return HttpResponse.json({ id: 9, username: 'ann', enabled: true }, { status: 201 })
    }),
    http.put('/api/customers/1/account', async ({ request }) => {
      const body = (await request.json()) as { enabled: boolean }
      calls.puts.push(body)
      return HttpResponse.json({ id: 9, username: 'ann', enabled: body.enabled })
    }),
  )
  return calls
}

async function loginPanel(): Promise<HTMLElement> {
  return screen.findByRole('region', { name: 'Login' })
}

describe('CustomerAccountPanel', () => {
  it('creates a login for the customer and then toggles it', async () => {
    const calls = serveCard(aCustomer({ id: 1, fullName: 'Ann Smith' }))
    signInAs('admin')
    const { user } = renderApp('/customers/1')

    const panel = await loginPanel()
    expect(within(panel).getByText('No login yet.')).toBeInTheDocument()
    await user.type(within(panel).getByLabelText('Username'), 'ann')
    await user.type(within(panel).getByLabelText('Password'), 'customer-pass')
    await user.click(within(panel).getByRole('button', { name: 'Create login' }))

    expect(await within(panel).findByText('Login ann was created.')).toBeInTheDocument()
    expect(calls.posts).toEqual([{ username: 'ann', password: 'customer-pass' }])
    expect(within(panel).getByText('ann')).toBeInTheDocument()
    expect(within(panel).getByText('Enabled')).toBeInTheDocument()
    expect(within(panel).queryByLabelText('Password')).not.toBeInTheDocument()

    await user.click(within(panel).getByRole('button', { name: 'Disable login' }))

    expect(await within(panel).findByText('Login ann was disabled.')).toBeInTheDocument()
    expect(within(panel).getByText('Disabled')).toBeInTheDocument()

    await user.click(within(panel).getByRole('button', { name: 'Enable login' }))

    expect(await within(panel).findByText('Login ann was enabled.')).toBeInTheDocument()
    expect(calls.puts).toEqual([{ enabled: false }, { enabled: true }])
  })

  it('shows the 409 when the customer already has a login or the username is taken', async () => {
    serveCard(aCustomer({ id: 1 }))
    server.use(
      http.post('/api/customers/1/account', () =>
        problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'Customer 1 already has a login.',
        }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/customers/1')

    const panel = await loginPanel()
    await user.type(within(panel).getByLabelText('Username'), 'ann')
    await user.type(within(panel).getByLabelText('Password'), 'customer-pass')
    await user.click(within(panel).getByRole('button', { name: 'Create login' }))

    expect(await within(panel).findByRole('alert')).toHaveTextContent('Customer 1 already has a login.')
    expect(within(panel).getByLabelText('Username')).toHaveValue('ann')
    expect(within(panel).getByLabelText('Password')).toHaveValue('')
  })

  it('validates username and password on the client and shows server field errors', async () => {
    serveCard(aCustomer({ id: 1 }))
    server.use(
      http.post('/api/customers/1/account', () =>
        problem(400, {
          type: 'urn:car-repair:problem:validation-failed',
          title: 'Validation failed',
          detail: 'The request has invalid fields.',
          errors: [{ field: 'password', message: 'is longer than 72 bytes' }],
        }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/customers/1')

    const panel = await loginPanel()
    await user.type(within(panel).getByLabelText('Username'), 'a b')
    await user.type(within(panel).getByLabelText('Password'), 'short')
    await user.click(within(panel).getByRole('button', { name: 'Create login' }))

    expect(within(panel).getByLabelText('Username')).toHaveAccessibleDescription(
      'Use only letters, digits and . _ @ - (no spaces).',
    )
    expect(within(panel).getByLabelText('Password')).toHaveAccessibleDescription(
      /Use at least 8 characters./,
    )

    await user.clear(within(panel).getByLabelText('Username'))
    await user.type(within(panel).getByLabelText('Username'), 'ann')
    await user.clear(within(panel).getByLabelText('Password'))
    await user.type(within(panel).getByLabelText('Password'), 'long-enough')
    await user.click(within(panel).getByRole('button', { name: 'Create login' }))

    expect(await within(panel).findByRole('alert')).toHaveTextContent('The request has invalid fields.')
    expect(within(panel).getByLabelText('Password')).toHaveAccessibleDescription(
      /is longer than 72 bytes/,
    )
  })

  it('shows a refused toggle and keeps the state', async () => {
    serveCard(aCustomer({ id: 1, account: { id: 9, username: 'ann', enabled: false } }))
    server.use(
      http.put('/api/customers/1/account', () =>
        problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'Customer 1 is deleted; its login cannot be enabled.',
        }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/customers/1')

    const panel = await loginPanel()
    await user.click(within(panel).getByRole('button', { name: 'Enable login' }))

    expect(await within(panel).findByRole('alert')).toHaveTextContent('Customer 1 is deleted; its login cannot be enabled.')
    expect(within(panel).getByText('Disabled')).toBeInTheDocument()
  })

  it('offers no new or re-enabled login for a deleted customer', async () => {
    serveCard(
      aCustomer({
        id: 1,
        deleted: true,
        deletedAt: '2026-12-05T10:00:00Z',
        account: { id: 9, username: 'ann', enabled: false },
      }),
    )
    signInAs('admin')
    renderApp('/customers/1')

    const panel = await loginPanel()
    expect(within(panel).getByText('ann')).toBeInTheDocument()
    expect(within(panel).getByText('A deleted customer cannot sign in.')).toBeInTheDocument()
    expect(within(panel).queryByRole('button')).not.toBeInTheDocument()
  })

  it('offers no login form for a deleted customer without a login', async () => {
    serveCard(aCustomer({ id: 1, deleted: true, deletedAt: '2026-12-05T10:00:00Z' }))
    signInAs('admin')
    renderApp('/customers/1')

    const panel = await loginPanel()
    expect(within(panel).getByText('No login. A deleted customer cannot sign in.')).toBeInTheDocument()
    expect(within(panel).queryByLabelText('Username')).not.toBeInTheDocument()
  })
})
