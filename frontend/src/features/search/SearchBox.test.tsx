import { screen, waitFor } from '@testing-library/react'
import { renderApp, signInAs } from '../../test/renderApp'
import { pageOf } from '../customers/customerTestData'
import { serveEmptyWorkOrderList } from '../workorders/workOrderTestData'
import { SEARCH_DEBOUNCE_MS } from './searchParams'
import { aSearchCustomer, serveSearch } from './searchTestData'

function searchBox(): HTMLElement {
  return screen.getByRole('searchbox', { name: 'Search customers and vehicles' })
}

/** Waits longer than the debounce, so a pending search would have been sent by now. */
async function pastTheDebounce(): Promise<void> {
  await new Promise((resolve) => setTimeout(resolve, SEARCH_DEBOUNCE_MS + 150))
}

beforeEach(() => {
  serveEmptyWorkOrderList()
})

describe('SearchBox', () => {
  it('sends one request after typing pauses, not one per keystroke', async () => {
    const calls = serveSearch(() => ({
      customers: pageOf([aSearchCustomer({ id: 1, fullName: 'Ann Smith' })], 0, 10, 1),
      vehicles: pageOf([], 0, 10, 0),
    }))
    signInAs('admin')
    const { user, currentUrl } = renderApp('/')

    await user.type(searchBox(), 'Ann Smith')
    // Typing is faster than the debounce: nothing has been sent yet.
    expect(calls).toEqual([])

    expect(await screen.findByRole('heading', { name: 'Search results for "Ann Smith"' })).toBeInTheDocument()
    expect(await screen.findByRole('link', { name: 'Ann Smith' })).toBeInTheDocument()
    await pastTheDebounce()
    expect(calls).toEqual([{ q: 'Ann Smith', page: '0', size: '10' }])
    expect(currentUrl()).toBe('/search?q=Ann+Smith')
  })

  it('searches at once on Enter and does not send the pending search again', async () => {
    const calls = serveSearch()
    signInAs('admin')
    const { user, currentUrl } = renderApp('/')

    await user.type(searchBox(), 'AB 12{Enter}')

    expect(await screen.findByText('No customers or vehicles match "AB 12".')).toBeInTheDocument()
    await pastTheDebounce()
    expect(calls).toEqual([{ q: 'AB 12', page: '0', size: '10' }])
    expect(currentUrl()).toBe('/search?q=AB+12')
  })

  it('needs at least 2 characters after trimming before it searches', async () => {
    const calls = serveSearch()
    signInAs('admin')
    const { user, currentUrl } = renderApp('/')

    await user.type(searchBox(), ' A ')
    expect(searchBox()).toHaveAccessibleDescription('Type at least 2 characters.')
    await pastTheDebounce()
    await user.keyboard('{Enter}')
    await pastTheDebounce()

    expect(calls).toEqual([])
    expect(currentUrl()).toBe('/work-orders')

    await user.type(searchBox(), 'B')
    expect(searchBox()).not.toHaveAccessibleDescription()
    await waitFor(() => {
      expect(calls).toEqual([{ q: 'A B', page: '0', size: '10' }])
    })
  })

  it('replaces the results with a new search typed on the results page', async () => {
    const calls = serveSearch()
    signInAs('admin')
    const { user, currentUrl } = renderApp('/search?q=Ann')

    expect(await screen.findByText('No customers or vehicles match "Ann".')).toBeInTheDocument()
    expect(searchBox()).toHaveValue('Ann')

    await user.clear(searchBox())
    await user.type(searchBox(), 'Bob')

    expect(await screen.findByText('No customers or vehicles match "Bob".')).toBeInTheDocument()
    expect(calls.map((call) => call.q)).toEqual(['Ann', 'Bob'])
    expect(currentUrl()).toBe('/search?q=Bob')
  })

  it('is shown to an administrator only', async () => {
    signInAs('admin')
    const { unmount } = renderApp('/')
    expect(searchBox()).toBeInTheDocument()
    unmount()

    signInAs('mechanic')
    const mechanic = renderApp('/')
    expect(await screen.findByRole('heading', { name: 'My work orders' })).toBeInTheDocument()
    expect(screen.queryByRole('search')).not.toBeInTheDocument()
    mechanic.unmount()

    signInAs('customer')
    renderApp('/')
    expect(await screen.findByRole('heading', { name: 'My orders' })).toBeInTheDocument()
    expect(screen.queryByRole('search')).not.toBeInTheDocument()
  })
})
