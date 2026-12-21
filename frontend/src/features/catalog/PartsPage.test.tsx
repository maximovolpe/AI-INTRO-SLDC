import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import type { Part } from './catalogApi'
import { CATALOG_PAGE_SIZE } from './CatalogList'
import { aPart } from './catalogTestData'

function serveParts(parts: Part[]) {
  const store = { rows: [...parts], listRequests: [] as URLSearchParams[], puts: [] as { id: number; body: unknown }[] }
  server.use(
    http.get('/api/parts', ({ request }) => {
      const params = new URL(request.url).searchParams
      store.listRequests.push(params)
      const page = Number(params.get('page') ?? '0')
      const size = Number(params.get('size') ?? '20')
      const active = params.get('active')
      const rows = store.rows.filter((row) => active === null || String(row.active) === active)
      return HttpResponse.json(pageOf(rows.slice(page * size, page * size + size), page, size, rows.length))
    }),
    http.put('/api/parts/:id', async ({ params, request }) => {
      const id = Number(params.id)
      const body = (await request.json()) as Omit<Part, 'id'>
      store.puts.push({ id, body })
      store.rows = store.rows.map((row) => (row.id === id ? { ...row, ...body } : row))
      return HttpResponse.json({ id, ...body })
    }),
  )
  return store
}

function rowOf(sku: string): HTMLElement {
  const row = screen.getByRole('cell', { name: sku }).closest('tr')
  if (row === null) throw new Error(`No row for ${sku}`)
  return row
}

describe('PartsPage', () => {
  it('lists purchase and sale prices and requests the page named in the address', async () => {
    const parts = Array.from({ length: CATALOG_PAGE_SIZE * 2 + 2 }, (_, index) => aPart({ id: index + 1 }))
    parts[40] = aPart({ id: 41, sku: 'FILTER-01', name: 'Oil filter', purchasePrice: 4.2, salePrice: 9 })
    const store = serveParts(parts)
    signInAs('admin')
    const { user } = renderApp('/parts?page=3')

    await screen.findByRole('cell', { name: 'FILTER-01' })
    const row = rowOf('FILTER-01')
    expect(within(row).getByText('4.20')).toBeInTheDocument()
    expect(within(row).getByText('9.00')).toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: 'Purchase price' })).toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: 'Sale price' })).toBeInTheDocument()
    expect(store.listRequests).toHaveLength(1)
    expect(Object.fromEntries(store.listRequests[0] ?? [])).toEqual({ page: '2', size: String(CATALOG_PAGE_SIZE) })
    expect(screen.getByText('Page 3 of 3 (42 parts)')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Previous' }))

    expect(await screen.findByRole('cell', { name: 'PRT-021' })).toBeInTheDocument()
    expect(store.listRequests.at(-1)?.get('page')).toBe('1')
  })

  it('reactivates a retired part with a full replacement', async () => {
    const store = serveParts([aPart({ id: 2, sku: 'PAD-1', name: 'Brake pad', purchasePrice: 10, salePrice: 25.5, active: false })])
    signInAs('admin')
    const { user } = renderApp('/parts')

    await screen.findByRole('cell', { name: 'PAD-1' })
    await user.click(screen.getByRole('button', { name: 'Reactivate PAD-1 Brake pad' }))

    expect(await screen.findByText('PAD-1 Brake pad was reactivated.')).toBeInTheDocument()
    expect(store.puts).toEqual([
      { id: 2, body: { sku: 'PAD-1', name: 'Brake pad', purchasePrice: 10, salePrice: 25.5, active: true } },
    ])
  })

  it('shows a refused retire (403) and keeps the row', async () => {
    serveParts([aPart({ id: 2, sku: 'PAD-1', name: 'Brake pad' })])
    server.use(
      http.put('/api/parts/2', () =>
        problem(403, { type: 'urn:car-repair:problem:forbidden', title: 'Forbidden', detail: 'Access is denied.' }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/parts')

    await screen.findByRole('cell', { name: 'PAD-1' })
    await user.click(screen.getByRole('button', { name: 'Retire PAD-1 Brake pad' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Access is denied.')
    expect(within(rowOf('PAD-1')).getByText('Active')).toBeInTheDocument()
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', (role) => {
    signInAs(role)
    renderApp('/parts')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Parts' })).not.toBeInTheDocument()
  })
})
