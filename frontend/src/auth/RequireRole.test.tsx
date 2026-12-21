import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { signInAs } from '../test/renderApp'
import { AuthProvider } from './AuthContext'
import { RequireRole } from './RequireRole'

function renderGuarded(path: string) {
  return render(
    <AuthProvider>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/login" element={<h1>Login screen</h1>} />
          <Route
            path="/admin-only"
            element={
              <RequireRole roles={['ADMIN']}>
                <h1>Admin content</h1>
              </RequireRole>
            }
          />
          <Route
            path="/staff"
            element={
              <RequireRole roles={['ADMIN', 'MECHANIC']}>
                <h1>Staff content</h1>
              </RequireRole>
            }
          />
          <Route path="/" element={<h1>Start page</h1>} />
          <Route
            path="/mechanic-only"
            element={
              <RequireRole roles={['MECHANIC']} redirectOthers>
                <h1>Mechanic content</h1>
              </RequireRole>
            }
          />
          <Route
            path="/any"
            element={
              <RequireRole>
                <h1>Signed-in content</h1>
              </RequireRole>
            }
          />
        </Routes>
      </MemoryRouter>
    </AuthProvider>,
  )
}

describe('RequireRole', () => {
  it('blocks a role that is not listed', () => {
    signInAs('mechanic')
    renderGuarded('/admin-only')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    expect(screen.queryByText('Admin content')).not.toBeInTheDocument()
  })

  it('blocks a customer from a staff page', () => {
    signInAs('customer')
    renderGuarded('/staff')

    expect(screen.getByRole('alert')).toHaveTextContent('Your role does not give access to this page.')
    expect(screen.queryByText('Staff content')).not.toBeInTheDocument()
  })

  it('sends another role to its start page instead of blocking when asked to', () => {
    signInAs('customer')
    renderGuarded('/mechanic-only')

    expect(screen.getByRole('heading', { name: 'Start page' })).toBeInTheDocument()
    expect(screen.queryByText('Mechanic content')).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Access denied' })).not.toBeInTheDocument()
  })

  it('still sends an anonymous visitor of a redirecting route to the login', () => {
    renderGuarded('/mechanic-only')

    expect(screen.getByRole('heading', { name: 'Login screen' })).toBeInTheDocument()
  })

  it('lets a listed role through', () => {
    signInAs('mechanic')
    renderGuarded('/staff')

    expect(screen.getByRole('heading', { name: 'Staff content' })).toBeInTheDocument()
  })

  it('lets any signed-in role through when no roles are given', () => {
    signInAs('customer')
    renderGuarded('/any')

    expect(screen.getByRole('heading', { name: 'Signed-in content' })).toBeInTheDocument()
  })

  it('sends an anonymous visitor to the login', () => {
    renderGuarded('/admin-only')

    expect(screen.getByRole('heading', { name: 'Login screen' })).toBeInTheDocument()
    expect(screen.queryByText('Admin content')).not.toBeInTheDocument()
  })

  it('ignores an expired session', () => {
    sessionStorage.setItem(
      'car-repair-station.session',
      JSON.stringify({
        token: 'expired',
        expiresAt: Date.now() - 1,
        user: { username: 'admin', role: 'ADMIN', accountId: 1, employeeId: 1, customerId: null },
      }),
    )
    renderGuarded('/admin-only')

    expect(screen.getByRole('heading', { name: 'Login screen' })).toBeInTheDocument()
  })
})
