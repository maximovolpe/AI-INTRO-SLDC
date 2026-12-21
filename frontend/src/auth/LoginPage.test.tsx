import { screen } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { readSession } from '../api/session'
import { problem, TEST_USERS, tokenFor } from '../test/handlers'
import { renderApp } from '../test/renderApp'
import { server } from '../test/server'
import { serveEmptyCustomerOrders } from '../features/customer/portalTestData'
import { serveEmptyWorkOrderList } from '../features/workorders/workOrderTestData'

// The ADMIN start page is the work order table, which loads its list and the mechanic filter; the MECHANIC start page
// loads the same list and the CUSTOMER start page their own orders.
beforeEach(() => {
  serveEmptyWorkOrderList()
  serveEmptyCustomerOrders()
})

describe('LoginPage', () => {
  it('stores the session and redirects to the start page of the role', async () => {
    const { user } = renderApp('/login')

    await user.type(screen.getByLabelText('Username'), 'admin')
    await user.type(screen.getByLabelText('Password'), TEST_USERS.admin.password)
    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByRole('heading', { name: 'Work orders' })).toBeInTheDocument()
    expect(screen.getByRole('navigation', { name: 'Main' })).toBeInTheDocument()
    const session = readSession()
    expect(session?.token).toBe(tokenFor('admin'))
    expect(session?.user).toEqual({
      username: 'admin',
      role: 'ADMIN',
      accountId: 1,
      employeeId: 1,
      customerId: null,
    })
    expect(session?.expiresAt).toBeGreaterThan(Date.now())
  })

  it('returns to the page the visitor asked for before signing in', async () => {
    const { user } = renderApp('/customers')

    expect(await screen.findByRole('heading', { name: 'Car Repair Station' })).toBeInTheDocument()
    await user.type(screen.getByLabelText('Username'), 'admin')
    await user.type(screen.getByLabelText('Password'), TEST_USERS.admin.password)
    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByRole('heading', { name: 'Customers' })).toBeInTheDocument()
  })

  it('shows the problem detail for a wrong password and stores nothing', async () => {
    const { user } = renderApp('/login')

    await user.type(screen.getByLabelText('Username'), 'admin')
    await user.type(screen.getByLabelText('Password'), 'wrong-password')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Authentication is required to access this resource.')
    expect(screen.getByLabelText('Password')).toHaveValue('')
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeEnabled()
    expect(readSession()).toBeNull()
    expect(sessionStorage.length).toBe(0)
  })

  it('validates empty fields on the client without calling the server', async () => {
    let calls = 0
    server.use(
      http.post('/api/auth/login', () => {
        calls += 1
        return HttpResponse.json({})
      }),
    )
    const { user } = renderApp('/login')

    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(screen.getByText('Enter your username.')).toBeInTheDocument()
    expect(screen.getByText('Enter your password.')).toBeInTheDocument()
    expect(screen.getByLabelText('Username')).toHaveAttribute('aria-invalid', 'true')
    expect(calls).toBe(0)
  })

  it('shows server field errors from a 400 problem next to the fields', async () => {
    server.use(
      http.post('/api/auth/login', () =>
        problem(400, {
          type: 'urn:car-repair:problem:validation-error',
          title: 'Validation failed',
          detail: 'The request contains invalid fields.',
          errors: [{ field: 'username', message: 'size must be between 0 and 100' }],
        }),
      ),
    )
    const { user } = renderApp('/login')

    await user.type(screen.getByLabelText('Username'), 'someone')
    await user.type(screen.getByLabelText('Password'), 'secret')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('The request contains invalid fields.')
    expect(screen.getByText('size must be between 0 and 100')).toBeInTheDocument()
  })

  it('redirects a signed-in user away from the login page', async () => {
    const { user } = renderApp('/login')
    await user.type(screen.getByLabelText('Username'), 'carla')
    await user.type(screen.getByLabelText('Password'), TEST_USERS.customer.password)
    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByRole('heading', { name: 'My orders' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Password')).not.toBeInTheDocument()
  })
})
