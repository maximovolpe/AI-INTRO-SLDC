import { screen, within } from '@testing-library/react'
import { act } from 'react'
import { apiGet } from '../api/client'
import { readSession } from '../api/session'
import { unauthenticated } from '../test/handlers'
import { renderApp, signInAs } from '../test/renderApp'
import { server } from '../test/server'
import { http } from 'msw'
import { serveEmptyCustomerOrders } from '../features/customer/portalTestData'
import { serveEmptyWorkOrderList } from '../features/workorders/workOrderTestData'

// The ADMIN start page is the work order table, which loads its list and the mechanic filter; the MECHANIC start page
// loads the same list and the CUSTOMER start page their own orders.
beforeEach(() => {
  serveEmptyWorkOrderList()
  serveEmptyCustomerOrders()
})

function navigationLabels(): string[] {
  const nav = screen.getByRole('navigation', { name: 'Main' })
  return within(nav)
    .getAllByRole('link')
    .map((link) => link.textContent)
}

describe('AppShell navigation', () => {
  it('shows the administration entries to an ADMIN', () => {
    signInAs('admin')
    renderApp('/')

    expect(navigationLabels()).toEqual(['Work orders', 'Customers', 'Services', 'Parts', 'Employees', 'Audit log'])
    expect(screen.getByRole('heading', { name: 'Work orders' })).toBeInTheDocument()
    expect(screen.getByText('admin (Administrator)')).toBeInTheDocument()
  })

  it('shows only the assigned work to a MECHANIC', () => {
    signInAs('mechanic')
    renderApp('/')

    expect(navigationLabels()).toEqual(['My work orders'])
    expect(screen.getByRole('heading', { name: 'My work orders' })).toBeInTheDocument()
    expect(screen.getByText('mike (Mechanic)')).toBeInTheDocument()
  })

  it('shows only their own orders and vehicles to a CUSTOMER', () => {
    signInAs('customer')
    renderApp('/')

    expect(navigationLabels()).toEqual(['My orders', 'My vehicles'])
    expect(screen.getByRole('heading', { name: 'My orders' })).toBeInTheDocument()
    expect(screen.getByText('carla (Customer)')).toBeInTheDocument()
  })

  it('blocks a MECHANIC who opens an ADMIN address directly', () => {
    signInAs('mechanic')
    renderApp('/customers')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    expect(navigationLabels()).not.toContain('Customers')
  })

  it('navigates between entries', async () => {
    signInAs('admin')
    const { user } = renderApp('/')

    await user.click(screen.getByRole('link', { name: 'Employees' }))

    expect(screen.getByRole('heading', { name: 'Employees' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Employees' })).toHaveAttribute('aria-current', 'page')
  })

  it('signs out and returns to the login', async () => {
    signInAs('admin')
    const { user } = renderApp('/')

    await user.click(screen.getByRole('button', { name: 'Sign out' }))

    expect(screen.getByLabelText('Username')).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Main' })).not.toBeInTheDocument()
    expect(readSession()).toBeNull()
  })

  it('returns to the login when the server answers 401', async () => {
    signInAs('admin')
    server.use(http.get('/api/probe', () => unauthenticated()))
    renderApp('/')

    await act(async () => {
      await apiGet('/api/probe').catch(() => undefined)
    })

    expect(screen.getByLabelText('Username')).toBeInTheDocument()
    expect(readSession()).toBeNull()
  })

  it('shows a not-found page for an unknown address', () => {
    signInAs('admin')
    renderApp('/no-such-page')

    expect(screen.getByRole('heading', { name: 'Page not found' })).toBeInTheDocument()
  })
})
