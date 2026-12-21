import { screen } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { problem } from '../../test/handlers'
import { renderApp, signInAs, type RenderAppResult } from '../../test/renderApp'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import { aPart } from './catalogTestData'

function serveEmptyList() {
  server.use(http.get('/api/parts', () => HttpResponse.json(pageOf([], 0, 20, 0))))
}

async function fillPart(user: RenderAppResult['user']) {
  await user.type(await screen.findByLabelText('SKU'), 'filter-01')
  await user.type(screen.getByLabelText('Name'), 'Oil filter')
  await user.type(screen.getByLabelText('Purchase price'), '4.20')
  await user.type(screen.getByLabelText('Sale price'), '9')
}

describe('PartForm', () => {
  it('creates a part with purchase and sale price and returns to the list', async () => {
    serveEmptyList()
    const bodies: unknown[] = []
    server.use(
      http.post('/api/parts', async ({ request }) => {
        bodies.push(await request.json())
        return HttpResponse.json(aPart({ id: 9, sku: 'FILTER-01' }), { status: 201 })
      }),
    )
    signInAs('admin')
    const { user, currentUrl } = renderApp('/parts/new')

    expect(await screen.findByLabelText('Purchase price')).toHaveAccessibleDescription(
      'What the shop pays; visible to administrators only.',
    )
    await fillPart(user)
    await user.click(screen.getByRole('button', { name: 'Create part' }))

    expect(await screen.findByText('Part FILTER-01 was created.')).toBeInTheDocument()
    expect(bodies).toEqual([{ sku: 'filter-01', name: 'Oil filter', purchasePrice: 4.2, salePrice: 9 }])
    expect(currentUrl()).toBe('/parts')
  })

  it('validates prices on the client and sends nothing', async () => {
    signInAs('admin')
    const { user } = renderApp('/parts/new')

    await user.type(await screen.findByLabelText('SKU'), 'F1')
    await user.type(screen.getByLabelText('Name'), 'Filter')
    await user.type(screen.getByLabelText('Purchase price'), '-1')
    await user.type(screen.getByLabelText('Sale price'), 'abc')
    await user.click(screen.getByRole('button', { name: 'Create part' }))

    expect(screen.getByLabelText('Purchase price')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Sale price')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('SKU')).toHaveAttribute('aria-invalid', 'false')
  })

  it('shows the server field errors of a 400 problem', async () => {
    server.use(
      http.post('/api/parts', () =>
        problem(400, {
          type: 'urn:car-repair:problem:validation-failed',
          title: 'Validation failed',
          detail: 'The request has invalid fields.',
          errors: [
            { field: 'salePrice', message: 'must be greater than or equal to 0.00' },
            { field: 'name', message: 'size must be between 0 and 200' },
          ],
        }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/parts/new')

    await fillPart(user)
    await user.click(screen.getByRole('button', { name: 'Create part' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('The request has invalid fields.')
    expect(screen.getByLabelText('Sale price')).toHaveAccessibleDescription(
      /must be greater than or equal to 0.00/,
    )
    expect(screen.getByLabelText('Name')).toHaveAccessibleDescription('size must be between 0 and 200')
    expect(screen.getByLabelText('Purchase price')).toHaveAttribute('aria-invalid', 'false')
  })

  it('shows the message of a duplicate SKU (409)', async () => {
    server.use(
      http.post('/api/parts', () =>
        problem(409, {
          type: 'urn:car-repair:problem:data-conflict',
          title: 'Conflict',
          detail: 'A part with SKU FILTER-01 already exists.',
        }),
      ),
    )
    signInAs('admin')
    const { user, currentUrl } = renderApp('/parts/new')

    await fillPart(user)
    await user.click(screen.getByRole('button', { name: 'Create part' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('A part with SKU FILTER-01 already exists.')
    expect(currentUrl()).toBe('/parts/new')
  })

  it('edits a part with a full replacement and shows a duplicate SKU on save', async () => {
    serveEmptyList()
    const bodies: unknown[] = []
    let conflict = true
    server.use(
      http.get('/api/parts/4', () =>
        HttpResponse.json(aPart({ id: 4, sku: 'PAD-1', name: 'Brake pad', purchasePrice: 10, salePrice: 25.5 })),
      ),
      http.put('/api/parts/4', async ({ request }) => {
        bodies.push(await request.json())
        if (conflict) {
          conflict = false
          return problem(409, {
            type: 'urn:car-repair:problem:data-conflict',
            title: 'Conflict',
            detail: 'A part with SKU PAD-2 already exists.',
          })
        }
        return HttpResponse.json(aPart({ id: 4, sku: 'PAD-3' }))
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/parts/4/edit')

    expect(await screen.findByLabelText('Purchase price')).toHaveValue('10.00')
    expect(screen.getByLabelText('Sale price')).toHaveValue('25.50')
    await user.clear(screen.getByLabelText('SKU'))
    await user.type(screen.getByLabelText('SKU'), 'PAD-2')
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('A part with SKU PAD-2 already exists.')

    await user.clear(screen.getByLabelText('SKU'))
    await user.type(screen.getByLabelText('SKU'), 'PAD-3')
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText('Part PAD-3 was saved.')).toBeInTheDocument()
    expect(bodies).toEqual([
      { sku: 'PAD-2', name: 'Brake pad', purchasePrice: 10, salePrice: 25.5, active: true },
      { sku: 'PAD-3', name: 'Brake pad', purchasePrice: 10, salePrice: 25.5, active: true },
    ])
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', (role) => {
    signInAs(role)
    renderApp('/parts/4/edit')

    expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
  })
})
