import { screen, waitFor, within } from '@testing-library/react'
import { http } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import { PHONE_MATCH_HINT, SEARCH_DEBOUNCE_MS } from './searchParams'
import { aSearchCustomer, aSearchVehicle, serveSearch } from './searchTestData'

function group(name: RegExp): HTMLElement {
  return screen.getByRole('region', { name })
}

describe('SearchResultsPage', () => {
  it('groups customers and vehicles and links every result to its card', async () => {
    const calls = serveSearch(() => ({
      customers: pageOf(
        [
          aSearchCustomer({ id: 1, fullName: 'Ann Smith', phone: '+493012345', email: 'ann@example.com' }),
          aSearchCustomer({ id: 2, fullName: 'Bob Smithers', phone: '0301111' }),
        ],
        0,
        10,
        2,
      ),
      vehicles: pageOf(
        [aSearchVehicle({ id: 4, customerId: 1, ownerName: 'Ann Smith', vin: 'SMI00000000000004', licensePlate: 'SM 104' })],
        0,
        10,
        1,
      ),
    }))
    signInAs('admin')
    renderApp('/search?q=Smi')

    expect(await screen.findByRole('heading', { name: 'Customers (2)' })).toBeInTheDocument()
    expect(calls).toEqual([{ q: 'Smi', page: '0', size: '10' }])
    expect(screen.getByRole('heading', { name: 'Search results for "Smi"' })).toBeInTheDocument()

    const customers = group(/^Customers/)
    expect(within(customers).getByRole('link', { name: 'Ann Smith' })).toHaveAttribute('href', '/customers/1')
    expect(within(customers).getByRole('link', { name: 'Bob Smithers' })).toHaveAttribute('href', '/customers/2')
    expect(within(customers).getByText('+493012345')).toBeInTheDocument()
    expect(within(customers).getByText('ann@example.com')).toBeInTheDocument()

    const vehicles = group(/^Vehicles/)
    expect(within(vehicles).getByRole('heading', { name: 'Vehicles (1)' })).toBeInTheDocument()
    expect(within(vehicles).getByRole('link', { name: 'Toyota Corolla (2018)' })).toHaveAttribute('href', '/vehicles/4')
    expect(within(vehicles).getByRole('link', { name: 'Ann Smith' })).toHaveAttribute('href', '/customers/1')
    expect(within(vehicles).getByText('SM 104')).toBeInTheDocument()
    expect(within(vehicles).getByText('SMI00000000000004')).toBeInTheDocument()

    // One page of each group: no pagination controls.
    expect(screen.queryByRole('navigation', { name: 'Pagination' })).not.toBeInTheDocument()
  })

  it('opens the card of a result', async () => {
    serveSearch(() => ({
      customers: pageOf([], 0, 10, 0),
      vehicles: pageOf([aSearchVehicle({ id: 4, modelYear: null })], 0, 10, 1),
    }))
    server.use(
      http.get('/api/vehicles/4', () => problem(404, { title: 'Not found', detail: 'Vehicle 4 was not found.' })),
    )
    signInAs('admin')
    const { user, currentUrl } = renderApp('/search?q=ABC')

    expect(await screen.findByText('No customers match.')).toBeInTheDocument()
    await user.click(screen.getByRole('link', { name: 'Toyota Corolla' }))

    expect(await screen.findByText('Vehicle 4 was not found.')).toBeInTheDocument()
    expect(currentUrl()).toBe('/vehicles/4')
  })

  it('pages both groups together with the paginated search endpoint', async () => {
    const calls = serveSearch(({ page }) => {
      const index = Number(page)
      const customers = Array.from({ length: index < 2 ? 10 : 5 }, (_, i) =>
        aSearchCustomer({ id: index * 10 + i + 1, fullName: `Customer ${String(index * 10 + i + 1)}` }),
      )
      const vehicles =
        index === 0
          ? Array.from({ length: 10 }, (_, i) => aSearchVehicle({ id: 100 + i, licensePlate: `PL ${String(100 + i)}` }))
          : index === 1
            ? [aSearchVehicle({ id: 110, licensePlate: 'PL 110' }), aSearchVehicle({ id: 111, licensePlate: 'PL 111' })]
            : []
      return { customers: pageOf(customers, index, 10, 25), vehicles: pageOf(vehicles, index, 10, 12) }
    })
    signInAs('admin')
    const { user, currentUrl } = renderApp('/search?q=Cu')

    const pagination = await screen.findByRole('navigation', { name: 'Pagination' })
    expect(within(pagination).getByText('Page 1 of 3 (37 results)')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Customers (25)' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Vehicles (12)' })).toBeInTheDocument()
    expect(within(pagination).getByRole('button', { name: 'Previous' })).toBeDisabled()

    await user.click(within(pagination).getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('link', { name: 'Customer 11' })).toBeInTheDocument()
    expect(within(group(/^Vehicles/)).getAllByRole('row')).toHaveLength(3)
    expect(currentUrl()).toBe('/search?q=Cu&page=2')

    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('link', { name: 'Customer 21' })).toBeInTheDocument()
    expect(screen.getByText('No more vehicles on this page.')).toBeInTheDocument()
    expect(screen.getByText('Page 3 of 3 (37 results)')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled()

    await user.click(screen.getByRole('button', { name: 'Previous' }))
    expect(await screen.findByRole('link', { name: 'Customer 11' })).toBeInTheDocument()

    expect(calls.map((call) => [call.page, call.size])).toEqual([
      ['0', '10'],
      ['1', '10'],
      ['2', '10'],
      ['1', '10'],
    ])
    expect(calls.every((call) => call.q === 'Cu')).toBe(true)
  })

  it('requests the page named in the address', async () => {
    const calls = serveSearch(({ page }) => ({
      customers: pageOf([aSearchCustomer({ id: 31, fullName: 'Customer 31' })], Number(page), 10, 31),
      vehicles: pageOf([], Number(page), 10, 0),
    }))
    signInAs('admin')
    renderApp('/search?q=Cu&page=4')

    expect(await screen.findByText('Page 4 of 4 (31 results)')).toBeInTheDocument()
    expect(calls).toEqual([{ q: 'Cu', page: '3', size: '10' }])
    expect(screen.getByText('No vehicles match.')).toBeInTheDocument()
  })

  it('shows an empty state when nothing matches', async () => {
    serveSearch()
    signInAs('admin')
    renderApp('/search?q=zz')

    expect(await screen.findByText('No customers or vehicles match "zz".')).toBeInTheDocument()
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
  })

  it('explains that phone numbers are matched from the start of the stored number', async () => {
    serveSearch()
    signInAs('admin')
    renderApp('/search?q=0301234')

    expect(await screen.findByText('No customers or vehicles match "0301234".')).toBeInTheDocument()
    expect(screen.getByText(PHONE_MATCH_HINT)).toBeInTheDocument()
    expect(PHONE_MATCH_HINT).toMatch(/matched from the start of the stored number/)
    expect(PHONE_MATCH_HINT).toMatch(/country code/)
  })

  it.each([
    ['/search', ''],
    ['/search?q=a', 'a'],
    ['/search?q=%20a%20', ' a '],
  ])('sends nothing for %s, which has fewer than 2 characters', async (path) => {
    const calls = serveSearch()
    signInAs('admin')
    renderApp(path)

    expect(screen.getByRole('alert')).toHaveTextContent('Type at least 2 characters in the search box.')
    await new Promise((resolve) => setTimeout(resolve, SEARCH_DEBOUNCE_MS))
    expect(calls).toEqual([])
  })

  it('sends nothing for a text over 100 characters', async () => {
    const calls = serveSearch()
    signInAs('admin')
    renderApp(`/search?q=${'x'.repeat(101)}`)

    expect(screen.getByRole('alert')).toHaveTextContent('Use at most 100 characters.')
    await new Promise((resolve) => setTimeout(resolve, SEARCH_DEBOUNCE_MS))
    expect(calls).toEqual([])
  })

  it('shows a server problem and searches again on request', async () => {
    let attempts = 0
    server.use(
      http.get('/api/search', () => {
        attempts += 1
        return problem(500, { title: 'Internal Server Error', detail: 'The search is not available right now.' })
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/search?q=Ann')

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('The search is not available right now.')

    serveSearch(() => ({
      customers: pageOf([aSearchCustomer({ id: 1, fullName: 'Ann Smith' })], 0, 10, 1),
      vehicles: pageOf([], 0, 10, 0),
    }))
    await user.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await screen.findByRole('link', { name: 'Ann Smith' })).toBeInTheDocument()
    expect(attempts).toBe(1)
  })

  it('shows the 403 problem when the server refuses the search', async () => {
    server.use(
      http.get('/api/search', () =>
        problem(403, { title: 'Forbidden', detail: 'You are not allowed to perform this operation.' }),
      ),
    )
    signInAs('admin')
    renderApp('/search?q=Ann')

    expect(await screen.findByRole('alert')).toHaveTextContent('You are not allowed to perform this operation.')
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', async (role) => {
    const calls = serveSearch()
    signInAs(role)
    renderApp('/search?q=Ann')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    expect(screen.queryByRole('search')).not.toBeInTheDocument()
    await waitFor(() => {
      expect(calls).toEqual([])
    })
  })
})
