import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import type { RepairService } from './catalogApi'
import { CATALOG_PAGE_SIZE } from './CatalogList'
import { aService } from './catalogTestData'

/** Serves `services` like the backend (paged, optional `active` filter) and records every request. */
function serveServices(services: RepairService[], options: { referencedIds?: number[] } = {}) {
  const store = {
    rows: [...services],
    listRequests: [] as URLSearchParams[],
    puts: [] as { id: number; body: unknown }[],
    deletes: [] as number[],
  }
  server.use(
    http.get('/api/services', ({ request }) => {
      const params = new URL(request.url).searchParams
      store.listRequests.push(params)
      const page = Number(params.get('page') ?? '0')
      const size = Number(params.get('size') ?? '20')
      const active = params.get('active')
      const rows = store.rows.filter((row) => active === null || String(row.active) === active)
      return HttpResponse.json(pageOf(rows.slice(page * size, page * size + size), page, size, rows.length))
    }),
    http.put('/api/services/:id', async ({ params, request }) => {
      const id = Number(params.id)
      const body = (await request.json()) as Omit<RepairService, 'id'>
      store.puts.push({ id, body })
      store.rows = store.rows.map((row) => (row.id === id ? { ...row, ...body } : row))
      return HttpResponse.json({ id, ...body })
    }),
    http.delete('/api/services/:id', ({ params }) => {
      const id = Number(params.id)
      store.deletes.push(id)
      if (options.referencedIds?.includes(id) === true) {
        return problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: `Service ${String(id)} is used by work order lines and cannot be deleted; deactivate it instead.`,
        })
      }
      store.rows = store.rows.filter((row) => row.id !== id)
      return new HttpResponse(null, { status: 204 })
    }),
  )
  return store
}

function rowOf(code: string): HTMLElement {
  const row = screen.getByRole('cell', { name: code }).closest('tr')
  if (row === null) throw new Error(`No row for ${code}`)
  return row
}

describe('ServicesPage', () => {
  it('lists the services with price per job and informational hours and requests the right page', async () => {
    const services = Array.from({ length: CATALOG_PAGE_SIZE + 3 }, (_, index) => aService({ id: index + 1 }))
    services[0] = aService({ id: 1, code: 'OIL-CHANGE', name: 'Oil change', price: 49.9, standardHours: 0.5 })
    const store = serveServices(services)
    signInAs('admin')
    const { user, currentUrl } = renderApp('/services')

    await screen.findByRole('cell', { name: 'OIL-CHANGE' })
    const row = rowOf('OIL-CHANGE')
    expect(screen.getByRole('columnheader', { name: 'Price per job' })).toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: 'Standard hours (informational)' })).toBeInTheDocument()
    expect(within(row).getByText('49.90')).toBeInTheDocument()
    expect(within(row).getByText('0.50')).toBeInTheDocument()
    expect(within(row).getByText('Active')).toBeInTheDocument()
    expect(Object.fromEntries(store.listRequests[0] ?? [])).toEqual({ page: '0', size: String(CATALOG_PAGE_SIZE) })

    const pagination = screen.getByRole('navigation', { name: 'Pagination' })
    expect(within(pagination).getByText('Page 1 of 2 (23 services)')).toBeInTheDocument()
    await user.click(within(pagination).getByRole('button', { name: 'Next' }))

    expect(await screen.findByRole('cell', { name: 'SVC-021' })).toBeInTheDocument()
    expect(Object.fromEntries(store.listRequests.at(-1) ?? [])).toEqual({ page: '1', size: String(CATALOG_PAGE_SIZE) })
    expect(currentUrl()).toBe('/services?page=2')
  })

  it('filters by the active state and keeps the filter in the address', async () => {
    const store = serveServices([aService({ id: 1 }), aService({ id: 2, active: false })])
    signInAs('admin')
    const { user, currentUrl } = renderApp('/services?page=1')

    await screen.findByRole('cell', { name: 'SVC-002' })
    await user.selectOptions(screen.getByLabelText('Show'), 'Retired only')

    expect(await screen.findByText('Page 1 of 1 (1 service)')).toBeInTheDocument()
    expect(screen.queryByRole('cell', { name: 'SVC-001' })).not.toBeInTheDocument()
    expect(store.listRequests.at(-1)?.get('active')).toBe('false')
    expect(store.listRequests.at(-1)?.get('page')).toBe('0')
    expect(currentUrl()).toBe('/services?active=false')
  })

  it('retires a service with a full replacement that changes only the active flag', async () => {
    const store = serveServices([aService({ id: 3, code: 'BRAKE', name: 'Brake check', price: 120, standardHours: 2 })])
    signInAs('admin')
    const { user } = renderApp('/services')

    await screen.findByRole('cell', { name: 'BRAKE' })
    await user.click(screen.getByRole('button', { name: 'Retire BRAKE Brake check' }))

    expect(await screen.findByText('BRAKE Brake check was retired.')).toBeInTheDocument()
    expect(store.puts).toEqual([
      { id: 3, body: { code: 'BRAKE', name: 'Brake check', standardHours: 2, price: 120, active: false } },
    ])
    expect(await screen.findByRole('button', { name: 'Reactivate BRAKE Brake check' })).toBeInTheDocument()
    expect(within(rowOf('BRAKE')).getByText('Retired')).toBeInTheDocument()
  })

  it('deletes an unused service after confirmation and shows the conflict for a referenced one', async () => {
    const store = serveServices([aService({ id: 1, code: 'USED' }), aService({ id: 2, code: 'UNUSED' })], {
      referencedIds: [1],
    })
    signInAs('admin')
    const { user } = renderApp('/services')

    await screen.findByRole('cell', { name: 'UNUSED' })
    await user.click(screen.getByRole('button', { name: 'Delete UNUSED Service 2' }))
    expect(screen.getByRole('alertdialog', { name: 'Delete service?' })).toBeInTheDocument()
    expect(store.deletes).toEqual([])
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Delete' }))

    expect(await screen.findByText('UNUSED Service 2 was deleted.')).toBeInTheDocument()
    expect(await screen.findByText('Page 1 of 1 (1 service)')).toBeInTheDocument()
    expect(screen.queryByRole('cell', { name: 'UNUSED' })).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Delete USED Service 1' }))
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Delete' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Service 1 is used by work order lines and cannot be deleted; deactivate it instead.',
    )
    expect(screen.getByRole('cell', { name: 'USED' })).toBeInTheDocument()
    expect(store.deletes).toEqual([2, 1])
  })

  it('shows empty and error states', async () => {
    let fail = true
    server.use(
      http.get('/api/services', () =>
        fail
          ? problem(500, { type: 'urn:car-repair:problem:internal-error', title: 'Internal error', detail: 'Boom.' })
          : HttpResponse.json(pageOf([], 0, CATALOG_PAGE_SIZE, 0)),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/services')

    expect(await screen.findByRole('alert')).toHaveTextContent('Boom.')
    fail = false
    await user.click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByText('No services found.')).toBeInTheDocument()
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', (role) => {
    signInAs(role)
    renderApp('/services')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Services' })).not.toBeInTheDocument()
  })
})
