import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { renderApp, signInAs } from '../test/renderApp'
import { server } from '../test/server'
import { pageOf } from '../features/customers/customerTestData'
import { serveEmptyWorkOrderList } from '../features/workorders/workOrderTestData'

/** Every screen added for the price list and the employees; all are ADMIN only. */
const ADMIN_SCREENS = [
  '/services',
  '/services/new',
  '/services/1/edit',
  '/parts',
  '/parts/new',
  '/parts/1/edit',
  '/employees',
  '/employees/new',
  '/employees/1/edit',
] as const

const ADMIN_LINKS = ['Services', 'Parts', 'Employees'] as const

function navigationLabels(): (string | null)[] {
  return within(screen.getByRole('navigation', { name: 'Main' }))
    .getAllByRole('link')
    .map((link) => link.textContent)
}

describe('price list and employee screens', () => {
  it.each(['mechanic', 'customer'] as const)('hides the navigation entries from a %s', (role) => {
    signInAs(role)
    renderApp('/')

    const labels = navigationLabels()
    for (const link of ADMIN_LINKS) expect(labels).not.toContain(link)
  })

  describe.each(['mechanic', 'customer'] as const)('for a %s', (role) => {
    // No handler serves these resources, so a page that tried to load anything would fail the test.
    it.each(ADMIN_SCREENS)('blocks %s', (path) => {
      signInAs(role)
      renderApp(path)

      expect(screen.getByRole('heading', { name: 'Access denied' })).toBeInTheDocument()
    })
  })

  it('shows the entries to an ADMIN and opens each list', async () => {
    serveEmptyWorkOrderList()
    server.use(
      http.get('/api/services', () => HttpResponse.json(pageOf([], 0, 20, 0))),
      http.get('/api/parts', () => HttpResponse.json(pageOf([], 0, 20, 0))),
    )
    signInAs('admin')
    const { user, currentUrl } = renderApp('/')

    for (const [link, path, empty] of [
      ['Services', '/services', 'No services found.'],
      ['Parts', '/parts', 'No parts found.'],
      ['Employees', '/employees', 'No employees found.'],
    ] as const) {
      await user.click(screen.getByRole('link', { name: link }))
      expect(await screen.findByText(empty)).toBeInTheDocument()
      expect(currentUrl()).toBe(path)
    }
  })
})
