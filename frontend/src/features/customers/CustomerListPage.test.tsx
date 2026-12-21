import { screen, waitFor, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { aCustomer, pageOf } from './customerTestData'
import type { Customer } from './customersApi'
import { CUSTOMER_PAGE_SIZE } from './CustomerListPage'

/** Serves `customers` like the backend: live rows only, paged by `page` and `size`, and records every request. */
function serveCustomers(customers: Customer[]) {
  const store = { rows: [...customers], listRequests: [] as URL[], deletedIds: [] as number[] }
  server.use(
    http.get('/api/customers', ({ request }) => {
      const url = new URL(request.url)
      store.listRequests.push(url)
      const page = Number(url.searchParams.get('page') ?? '0')
      const size = Number(url.searchParams.get('size') ?? '20')
      const live = store.rows.filter((row) => !row.deleted)
      return HttpResponse.json(pageOf(live.slice(page * size, page * size + size), page, size, live.length))
    }),
    http.delete('/api/customers/:id', ({ params }) => {
      const id = Number(params.id)
      store.deletedIds.push(id)
      store.rows = store.rows.map((row) => (row.id === id ? { ...row, deleted: true } : row))
      return new HttpResponse(null, { status: 204 })
    }),
  )
  return store
}

function manyCustomers(count: number): Customer[] {
  return Array.from({ length: count }, (_, index) => aCustomer({ id: index + 1 }))
}

function rowOf(name: string): HTMLElement {
  const row = screen.getByRole('cell', { name }).closest('tr')
  if (row === null) throw new Error(`No row for ${name}`)
  return row
}

describe('CustomerListPage', () => {
  it('renders the first page with pagination controls and requests the next page', async () => {
    const store = serveCustomers(manyCustomers(CUSTOMER_PAGE_SIZE + 5))
    signInAs('admin')
    const { user } = renderApp('/customers')

    expect(await screen.findByRole('cell', { name: 'Customer 1' })).toBeInTheDocument()
    expect(screen.getAllByRole('row')).toHaveLength(CUSTOMER_PAGE_SIZE + 1)
    const pagination = screen.getByRole('navigation', { name: 'Pagination' })
    expect(within(pagination).getByText('Page 1 of 2 (25 customers)')).toBeInTheDocument()
    expect(within(pagination).getByRole('button', { name: 'Previous' })).toBeDisabled()
    expect(store.listRequests[0]?.searchParams.get('page')).toBe('0')
    expect(store.listRequests[0]?.searchParams.get('size')).toBe(String(CUSTOMER_PAGE_SIZE))

    await user.click(within(pagination).getByRole('button', { name: 'Next' }))

    expect(await screen.findByRole('cell', { name: 'Customer 21' })).toBeInTheDocument()
    expect(screen.queryByRole('cell', { name: 'Customer 1' })).not.toBeInTheDocument()
    expect(store.listRequests.at(-1)?.searchParams.get('page')).toBe('1')
    expect(within(pagination).getByText('Page 2 of 2 (25 customers)')).toBeInTheDocument()
    expect(within(pagination).getByRole('button', { name: 'Next' })).toBeDisabled()

    await user.click(within(pagination).getByRole('button', { name: 'Previous' }))

    expect(await screen.findByRole('cell', { name: 'Customer 1' })).toBeInTheDocument()
    expect(store.listRequests.at(-1)?.searchParams.get('page')).toBe('0')
  })

  it('requests the page named in the address', async () => {
    const store = serveCustomers(manyCustomers(CUSTOMER_PAGE_SIZE * 2 + 1))
    signInAs('admin')
    renderApp('/customers?page=3')

    expect(await screen.findByRole('cell', { name: 'Customer 41' })).toBeInTheDocument()
    expect(store.listRequests).toHaveLength(1)
    expect(store.listRequests[0]?.searchParams.get('page')).toBe('2')
    expect(screen.getByText('Page 3 of 3 (41 customers)')).toBeInTheDocument()
  })

  it('shows the customer details of each row', async () => {
    serveCustomers([
      aCustomer({ id: 1, fullName: 'Ann Smith', phone: '+3725551234', email: null }),
      aCustomer({ id: 2, fullName: 'Bob Jones', account: { id: 9, username: 'bob', enabled: false } }),
    ])
    signInAs('admin')
    renderApp('/customers')

    await screen.findByRole('cell', { name: 'Ann Smith' })
    const ann = within(rowOf('Ann Smith'))
    expect(ann.getByText('+3725551234')).toBeInTheDocument()
    expect(ann.getByText('-')).toBeInTheDocument()
    expect(ann.getByText('None')).toBeInTheDocument()
    expect(within(rowOf('Bob Jones')).getByText('bob (disabled)')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Edit Ann Smith' })).toHaveAttribute('href', '/customers/1/edit')
    expect(screen.getByRole('link', { name: 'Ann Smith' })).toHaveAttribute('href', '/customers/1')
  })

  it('shows an empty state when there are no customers', async () => {
    serveCustomers([])
    signInAs('admin')
    renderApp('/customers')

    expect(await screen.findByText('No customers found.')).toBeInTheDocument()
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
    expect(screen.getByText('Page 1 of 1 (0 customers)')).toBeInTheDocument()
  })

  it('shows a loading state until the page arrives', async () => {
    serveCustomers([aCustomer()])
    signInAs('admin')
    renderApp('/customers')

    expect(screen.getByRole('status')).toHaveTextContent('Loading customers...')
    expect(await screen.findByRole('cell', { name: 'Customer 1' })).toBeInTheDocument()
    expect(screen.queryByText('Loading customers...')).not.toBeInTheDocument()
  })

  it('shows a server error and loads again on request', async () => {
    let calls = 0
    server.use(
      http.get('/api/customers', () => {
        calls += 1
        if (calls === 1) {
          return problem(500, {
            type: 'urn:car-repair:problem:internal-error',
            title: 'Internal server error',
            detail: 'An unexpected error occurred.',
          })
        }
        return HttpResponse.json(pageOf([aCustomer()], 0, CUSTOMER_PAGE_SIZE, 1))
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/customers')

    expect(await screen.findByRole('alert')).toHaveTextContent('An unexpected error occurred.')
    expect(screen.queryByRole('table')).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByRole('cell', { name: 'Customer 1' })).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('asks for confirmation before deleting and removes the row afterwards', async () => {
    const store = serveCustomers([aCustomer({ id: 1, fullName: 'Ann Smith' }), aCustomer({ id: 2, fullName: 'Bob Jones' })])
    signInAs('admin')
    const { user } = renderApp('/customers')

    await user.click(await screen.findByRole('button', { name: 'Delete Ann Smith' }))

    const dialog = screen.getByRole('alertdialog', { name: 'Delete customer?' })
    expect(dialog).toHaveTextContent('Ann Smith will be removed from the customer list.')
    expect(store.deletedIds).toEqual([])

    await user.click(within(dialog).getByRole('button', { name: 'Cancel' }))

    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()
    expect(store.deletedIds).toEqual([])
    expect(screen.getByRole('cell', { name: 'Ann Smith' })).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Delete Ann Smith' }))
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Delete' }))

    await waitFor(() => {
      expect(screen.queryByRole('cell', { name: 'Ann Smith' })).not.toBeInTheDocument()
    })
    expect(store.deletedIds).toEqual([1])
    expect(screen.getByRole('cell', { name: 'Bob Jones' })).toBeInTheDocument()
    expect(screen.getByText('Customer Ann Smith was deleted.')).toHaveAttribute('role', 'status')
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()
  })

  it('returns to the previous page when the last row of a page is deleted', async () => {
    const store = serveCustomers(manyCustomers(CUSTOMER_PAGE_SIZE + 1))
    signInAs('admin')
    const { user } = renderApp('/customers?page=2')

    await user.click(await screen.findByRole('button', { name: 'Delete Customer 21' }))
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Delete' }))

    expect(await screen.findByText('Page 1 of 1 (20 customers)')).toBeInTheDocument()
    expect(store.deletedIds).toEqual([21])
    expect(store.listRequests.at(-1)?.searchParams.get('page')).toBe('0')
  })

  it('keeps the row and shows the problem when the delete is refused', async () => {
    serveCustomers([aCustomer({ id: 1, fullName: 'Ann Smith' })])
    server.use(
      http.delete('/api/customers/:id', () =>
        problem(403, {
          type: 'urn:car-repair:problem:access-denied',
          title: 'Access denied',
          detail: 'You do not have permission to access this resource.',
        }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/customers')

    await user.click(await screen.findByRole('button', { name: 'Delete Ann Smith' }))
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Delete' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('You do not have permission to access this resource.')
    expect(screen.getByRole('cell', { name: 'Ann Smith' })).toBeInTheDocument()
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', (role) => {
    // No handler for /api/customers: any request would fail the test.
    signInAs(role)
    renderApp('/customers')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Customers' })).not.toBeInTheDocument()
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
  })
})
