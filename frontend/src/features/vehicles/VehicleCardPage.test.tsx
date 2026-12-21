import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import type { PageResponse } from '../../api/types'
import { problem } from '../../test/handlers'
import { renderApp, signInAs } from '../../test/renderApp'
import { readMultipart, type ReceivedPart } from '../../test/multipartFetch'
import { server } from '../../test/server'
import { aCustomer, aVehicle, pageOf } from '../customers/customerTestData'
import { aPngFile, aVehicleOrder, stubObjectUrls } from './vehicleTestData'
import type { Vehicle, VehicleOrder } from './vehiclesApi'

interface CardData {
  vehicle?: Vehicle
  /** Orders per zero-based page index. */
  orders?: (page: number) => PageResponse<VehicleOrder>
  hasPhoto?: boolean
}

/** Serves the calls of the card for vehicle 4 (owner: customer 1) and records what was requested. */
function serveCard({
  vehicle = aVehicle({ id: 4, customerId: 1, make: 'Toyota', model: 'Corolla', modelYear: 2018, vin: 'JTDBR32E300004444', licensePlate: 'ABC-123', mileage: 120500, color: 'Blue' }),
  orders = () => pageOf([], 0, 10, 0),
  hasPhoto = false,
}: CardData = {}) {
  const requests = { orders: [] as URLSearchParams[], photoGets: 0, uploads: [] as ReceivedPart[][] }
  let photo = hasPhoto
  server.use(
    http.get('/api/vehicles/4', () => HttpResponse.json(vehicle)),
    http.get('/api/customers/1', () => HttpResponse.json(aCustomer({ id: 1, fullName: 'Ann Smith' }))),
    http.get('/api/vehicles/4/work-orders', ({ request }) => {
      const params = new URL(request.url).searchParams
      requests.orders.push(params)
      return HttpResponse.json(orders(Number(params.get('page'))))
    }),
    http.get('/api/vehicles/4/photo', () => {
      requests.photoGets += 1
      return photo
        ? new HttpResponse(new Uint8Array([0x89, 0x50, 0x4e, 0x47]), { headers: { 'Content-Type': 'image/png' } })
        : problem(404, { type: 'urn:car-repair:problem:not-found', title: 'Not found', detail: 'The vehicle has no photo.' })
    }),
    http.put('/api/vehicles/4/photo', async ({ request }) => {
      requests.uploads.push(await readMultipart(request))
      photo = true
      return new HttpResponse(null, { status: 204 })
    }),
  )
  return requests
}

beforeEach(() => {
  stubObjectUrls()
})

describe('VehicleCardPage', () => {
  it('shows the details with owner and mileage and the history with each order customer and a link to the order', async () => {
    const requests = serveCard({
      orders: () =>
        pageOf(
          [
            aVehicleOrder({ id: 31, status: 'IN_PROGRESS', complaint: 'Brakes', intakeDate: '2026-12-10T08:00:00Z', total: 120.5, customer: { id: 1, fullName: 'Ann Smith', deleted: false } }),
            aVehicleOrder({ id: 12, status: 'CLOSED', complaint: 'Oil change', intakeDate: '2026-03-02T08:00:00Z', total: 89.9, customer: { id: 2, fullName: 'Bob Jones', deleted: true } }),
          ],
          0,
          10,
          2,
        ),
    })
    signInAs('admin')
    renderApp('/vehicles/4')

    expect(await screen.findByRole('heading', { name: 'Toyota Corolla (2018)' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Ann Smith' })).toHaveAttribute('href', '/customers/1')
    expect(screen.getByText('JTDBR32E300004444')).toBeInTheDocument()
    expect(screen.getByText('ABC-123')).toBeInTheDocument()
    expect(screen.getByText('120500 km')).toBeInTheDocument()
    expect(screen.getByText('Blue')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Edit' })).toHaveAttribute('href', '/vehicles/4/edit')
    expect(await screen.findByText('No photo yet.')).toBeInTheDocument()

    const table = await screen.findByRole('table', { name: 'Work order history' })
    const rows = within(table).getAllByRole('row').slice(1)
    expect(rows).toHaveLength(2)
    const [first, second] = rows as [HTMLElement, HTMLElement]
    expect(within(first).getByRole('link', { name: 'Order #31' })).toHaveAttribute('href', '/work-orders/31')
    expect(within(first).getByText('In progress')).toHaveClass('status-badge')
    expect(within(first).getByRole('link', { name: 'Ann Smith' })).toHaveAttribute('href', '/customers/1')
    expect(within(first).getByText('120.50')).toBeInTheDocument()
    expect(within(second).getByRole('link', { name: 'Order #12' })).toHaveAttribute('href', '/work-orders/12')
    expect(within(second).getByRole('link', { name: 'Bob Jones' })).toHaveAttribute('href', '/customers/2')
    expect(second).toHaveTextContent('Bob Jones (deleted)')
    expect(within(second).getByText('89.90')).toBeInTheDocument()
    expect(first.querySelector('time')?.getAttribute('dateTime')).toBe('2026-12-10T08:00:00Z')

    expect(requests.orders).toHaveLength(1)
    expect(Object.fromEntries(requests.orders[0] ?? [])).toEqual({ page: '0', size: '10', sort: 'intakeDate,desc' })
  })

  it('pages through the history endpoint', async () => {
    const requests = serveCard({
      orders: (page) =>
        page === 0
          ? pageOf(Array.from({ length: 10 }, (_, index) => aVehicleOrder({ id: 30 - index })), 0, 10, 12)
          : pageOf([aVehicleOrder({ id: 20 }), aVehicleOrder({ id: 19 })], 1, 10, 12),
    })
    signInAs('admin')
    const { user } = renderApp('/vehicles/4')

    expect(await screen.findByRole('link', { name: 'Order #30' })).toBeInTheDocument()
    const pages = screen.getByRole('navigation', { name: 'Work order pages' })
    expect(pages).toHaveTextContent('Page 1 of 2 (12 work orders)')
    expect(within(pages).getByRole('button', { name: 'Newer' })).toBeDisabled()

    await user.click(within(pages).getByRole('button', { name: 'Older' }))
    expect(await screen.findByRole('link', { name: 'Order #19' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Order #30' })).not.toBeInTheDocument()
    const second = screen.getByRole('navigation', { name: 'Work order pages' })
    expect(second).toHaveTextContent('Page 2 of 2 (12 work orders)')
    expect(within(second).getByRole('button', { name: 'Older' })).toBeDisabled()

    await user.click(within(second).getByRole('button', { name: 'Newer' }))
    expect(await screen.findByRole('link', { name: 'Order #30' })).toBeInTheDocument()
    expect(requests.orders.map((params) => params.get('page'))).toEqual(['0', '1', '0'])
    expect(requests.orders.every((params) => params.get('size') === '10')).toBe(true)
  })

  it('shows the empty history and a failed history load with a retry', async () => {
    let calls = 0
    serveCard()
    server.use(
      http.get('/api/vehicles/4/work-orders', () => {
        calls += 1
        return calls === 1
          ? problem(500, { type: 'urn:car-repair:problem:internal-error', title: 'Internal error', detail: 'Something went wrong.' })
          : HttpResponse.json(pageOf([], 0, 10, 0))
      }),
    )
    signInAs('admin')
    const { user } = renderApp('/vehicles/4')

    const alert = await screen.findByText('Something went wrong.')
    await user.click(within(alert.closest('[role="alert"]') as HTMLElement).getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('No work orders yet.')).toBeInTheDocument()
  })

  it('shows the stored photo', async () => {
    serveCard({ hasPhoto: true })
    signInAs('admin')
    renderApp('/vehicles/4')

    expect(await screen.findByRole('img', { name: 'Photo of Toyota Corolla (2018)' })).toHaveAttribute('src', 'blob:photo-1')
  })

  it('uploads a photo as multipart and refreshes the image', async () => {
    const requests = serveCard({ hasPhoto: true })
    signInAs('admin')
    const { user } = renderApp('/vehicles/4')

    expect(await screen.findByRole('img', { name: /Photo of/ })).toHaveAttribute('src', 'blob:photo-1')
    await user.upload(screen.getByLabelText(/^Photo \(PNG, JPEG or WebP/), aPngFile('new-car.png', 2048))
    await user.click(screen.getByRole('button', { name: 'Upload photo' }))

    expect(await screen.findByText('Photo uploaded.')).toBeInTheDocument()
    expect(requests.uploads).toHaveLength(1)
    expect(requests.uploads[0]).toEqual([{ name: 'file', fileName: 'new-car.png', contentType: 'image/png', size: 2048 }])
    expect(await screen.findByRole('img', { name: /Photo of/ })).toHaveAttribute('src', 'blob:photo-2')
    expect(requests.photoGets).toBe(2)
  })

  it('rejects a file over 5 MB on the client without sending it', async () => {
    const requests = serveCard()
    signInAs('admin')
    const { user } = renderApp('/vehicles/4')

    const input = await screen.findByLabelText(/^Photo \(PNG, JPEG or WebP, at most 5 MB\)/)
    await user.upload(input, aPngFile('huge.png', 5 * 1024 * 1024 + 1))

    expect(await screen.findByText('The file is larger than 5 MB. Choose a smaller photo.')).toBeInTheDocument()
    expect(input).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByRole('button', { name: 'Upload photo' })).toBeDisabled()
    expect(requests.uploads).toHaveLength(0)

    // A file of exactly the limit is accepted by the client.
    await user.upload(input, aPngFile('limit.png', 5 * 1024 * 1024))
    expect(screen.queryByText(/larger than 5 MB/)).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Upload photo' })).toBeEnabled()
  })

  it('rejects a file that is not a PNG, JPEG or WebP image on the client', async () => {
    const requests = serveCard()
    signInAs('admin')
    renderApp('/vehicles/4')
    const user = userEvent.setup({ applyAccept: false })

    await user.upload(
      await screen.findByLabelText(/^Photo \(PNG/),
      new File(['hello'], 'notes.txt', { type: 'text/plain' }),
    )
    expect(await screen.findByText('Choose a PNG, JPEG or WebP image.')).toBeInTheDocument()
    expect(requests.uploads).toHaveLength(0)
  })

  it('shows the problem when the server refuses the upload', async () => {
    serveCard()
    server.use(
      http.put('/api/vehicles/4/photo', () =>
        problem(413, { type: 'urn:car-repair:problem:payload-too-large', title: 'Payload too large', detail: 'The uploaded file is larger than allowed.' }),
      ),
    )
    signInAs('admin')
    const { user } = renderApp('/vehicles/4')

    await user.upload(await screen.findByLabelText(/^Photo \(PNG/), aPngFile())
    await user.click(screen.getByRole('button', { name: 'Upload photo' }))
    expect(await screen.findByText('The uploaded file is larger than allowed.')).toBeInTheDocument()
    expect(screen.getByText('No photo yet.')).toBeInTheDocument()
  })

  it('shows a deleted vehicle read-only with its history', async () => {
    serveCard({
      vehicle: aVehicle({ id: 4, customerId: 1, deleted: true, deletedAt: '2026-12-05T10:00:00Z' }),
      orders: () => pageOf([aVehicleOrder({ id: 8 })], 0, 10, 1),
    })
    signInAs('admin')
    renderApp('/vehicles/4')

    expect(await screen.findByText(/This vehicle was deleted on .+\. Its work order history stays readable\./)).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Edit' })).not.toBeInTheDocument()
    expect(screen.queryByLabelText(/^Photo \(PNG/)).not.toBeInTheDocument()
    expect(await screen.findByRole('link', { name: 'Order #8' })).toBeInTheDocument()
  })

  it('shows the problem of an unknown vehicle', async () => {
    server.use(
      http.get('/api/vehicles/99', () =>
        problem(404, { type: 'urn:car-repair:problem:not-found', title: 'Not found', detail: 'Vehicle 99 was not found.' }),
      ),
    )
    signInAs('admin')
    renderApp('/vehicles/99')

    expect(await screen.findByText('Vehicle 99 was not found.')).toBeInTheDocument()
  })

  it.each(['mechanic', 'customer'] as const)('is not available to a %s', async (role) => {
    signInAs(role)
    renderApp('/vehicles/4')

    expect(await screen.findByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
  })
})
