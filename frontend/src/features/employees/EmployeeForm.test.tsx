import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs, type RenderAppResult } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import { anEmployee } from './employeeTestData'

function serveEmptyList() {
  server.use(http.get('/api/employees', () => HttpResponse.json(pageOf([], 0, 20, 0))))
}

async function fillMechanic(user: RenderAppResult['user'], password: string) {
  await user.type(await screen.findByLabelText('Full name'), 'Mike Brown')
  await user.type(screen.getByLabelText('Hourly rate'), '42.50')
  await user.type(screen.getByLabelText('Specialization (optional)'), 'Brakes')
  await user.type(screen.getByLabelText('Username'), 'mike')
  await user.type(screen.getByLabelText('Password'), password)
}

describe('EmployeeForm', () => {
  it('creates a mechanic together with a login', async () => {
    serveEmptyList()
    const bodies: unknown[] = []
    server.use(
      http.post('/api/employees', async ({ request }) => {
        bodies.push(await request.json())
        return HttpResponse.json(
          anEmployee({
            id: 4,
            fullName: 'Mike Brown',
            account: { id: 8, username: 'mike', role: 'MECHANIC', enabled: true },
          }),
          { status: 201 },
        )
      }),
    )
    signInAs('admin')
    const { user, currentUrl } = renderApp('/employees/new')

    expect(await screen.findByLabelText('Role')).toHaveValue('MECHANIC')
    expect(screen.getByLabelText('Create a login now')).toBeChecked()
    await fillMechanic(user, 'secret-pass-1')
    await user.click(screen.getByRole('button', { name: 'Create employee' }))

    expect(await screen.findByText('Employee Mike Brown was created with login mike.')).toBeInTheDocument()
    expect(bodies).toEqual([
      {
        fullName: 'Mike Brown',
        role: 'MECHANIC',
        hourlyRate: 42.5,
        specialization: 'Brakes',
        account: { username: 'mike', password: 'secret-pass-1' },
      },
    ])
    expect(currentUrl()).toBe('/employees')
  })

  it('creates an administrator without a login when the login is switched off', async () => {
    serveEmptyList()
    const bodies: unknown[] = []
    server.use(
      http.post('/api/employees', async ({ request }) => {
        bodies.push(await request.json())
        return HttpResponse.json(anEmployee({ id: 5, fullName: 'Ada Admin', role: 'ADMIN' }), { status: 201 })
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/employees/new')

    await user.type(await screen.findByLabelText('Full name'), 'Ada Admin')
    await user.selectOptions(screen.getByLabelText('Role'), 'Administrator')
    await user.type(screen.getByLabelText('Hourly rate'), '0')
    await user.click(screen.getByLabelText('Create a login now'))
    expect(screen.queryByLabelText('Password')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Create employee' }))

    expect(await screen.findByText('Employee Ada Admin was created.')).toBeInTheDocument()
    expect(bodies).toEqual([{ fullName: 'Ada Admin', role: 'ADMIN', hourlyRate: 0, specialization: null }])
  })

  it('blocks a short password on the client and sends nothing', async () => {
    signInAs('admin')
    const { user } = renderApp('/employees/new')

    await fillMechanic(user, 'short')
    await user.click(screen.getByRole('button', { name: 'Create employee' }))

    expect(screen.getByLabelText('Password')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Password')).toHaveAccessibleDescription(
      /Use at least 8 characters./,
    )
    expect(screen.getByLabelText('Username')).toHaveAttribute('aria-invalid', 'false')
    // No POST handler exists: a request would fail the test.
  })

  it('shows nested server field errors and a taken username', async () => {
    let call = 0
    server.use(
      http.post('/api/employees', () => {
        call += 1
        if (call === 1) {
          return problem(400, {
            type: 'urn:car-repair:problem:validation-failed',
            title: 'Validation failed',
            detail: 'The request has invalid fields.',
            errors: [
              { field: 'account.username', message: 'may only contain letters, digits and . _ @ -' },
              { field: 'hourlyRate', message: 'must be greater than or equal to 0.00' },
            ],
          })
        }
        return problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'The username is already taken.',
        })
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/employees/new')

    await fillMechanic(user, 'secret-pass-1')
    await user.click(screen.getByRole('button', { name: 'Create employee' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('The request has invalid fields.')
    expect(screen.getByLabelText('Username')).toHaveAccessibleDescription('may only contain letters, digits and . _ @ -')
    expect(screen.getByLabelText('Hourly rate')).toHaveAccessibleDescription('must be greater than or equal to 0.00')
    expect(screen.getByLabelText('Password')).toHaveValue('')

    await user.type(screen.getByLabelText('Password'), 'secret-pass-1')
    await user.click(screen.getByRole('button', { name: 'Create employee' }))

    expect(await screen.findByText('The username is already taken.')).toBeInTheDocument()
  })

  it('edits an employee and creates the missing login from the login panel', async () => {
    serveEmptyList()
    const updates: unknown[] = []
    const logins: unknown[] = []
    server.use(
      http.get('/api/employees/4', () =>
        HttpResponse.json(anEmployee({ id: 4, fullName: 'Mike Brown', hourlyRate: 40, specialization: null })),
      ),
      http.post('/api/employees/4/account', async ({ request }) => {
        logins.push(await request.json())
        return HttpResponse.json({ id: 8, username: 'mike', role: 'MECHANIC', enabled: true }, { status: 201 })
      }),
      http.put('/api/employees/4', async ({ request }) => {
        updates.push(await request.json())
        return HttpResponse.json(anEmployee({ id: 4, fullName: 'Mike Brown' }))
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/employees/4/edit')

    expect(await screen.findByLabelText('Hourly rate')).toHaveValue('40.00')
    const panel = screen.getByRole('region', { name: 'Login' })
    await user.type(within(panel).getByLabelText('Username'), 'mike')
    await user.type(within(panel).getByLabelText('Password'), 'secret-pass-1')
    await user.click(within(panel).getByRole('button', { name: 'Create login' }))

    expect(await within(panel).findByText('Login mike was created.')).toBeInTheDocument()
    expect(logins).toEqual([{ username: 'mike', password: 'secret-pass-1' }])
    expect(within(panel).getByRole('button', { name: 'Disable login' })).toBeInTheDocument()

    await user.click(screen.getByLabelText('Active'))
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText('Employee Mike Brown was saved.')).toBeInTheDocument()
    expect(updates).toEqual([
      { fullName: 'Mike Brown', role: 'MECHANIC', hourlyRate: 40, specialization: null, active: false },
    ])
  })

  it('disables the login of an employee from the edit page', async () => {
    const puts: unknown[] = []
    server.use(
      http.get('/api/employees/4', () =>
        HttpResponse.json(
          anEmployee({ id: 4, fullName: 'Mike Brown', account: { id: 8, username: 'mike', role: 'MECHANIC', enabled: true } }),
        ),
      ),
      http.put('/api/employees/4/account', async ({ request }) => {
        puts.push(await request.json())
        return HttpResponse.json({ id: 8, username: 'mike', role: 'MECHANIC', enabled: false })
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/employees/4/edit')

    const panel = await screen.findByRole('region', { name: 'Login' })
    await user.click(within(panel).getByRole('button', { name: 'Disable login' }))

    expect(await within(panel).findByText('Login mike was disabled.')).toBeInTheDocument()
    expect(puts).toEqual([{ enabled: false }])
    expect(within(panel).getByText('Disabled')).toBeInTheDocument()
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', (role) => {
    signInAs(role)
    renderApp('/employees/new')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
  })
})
