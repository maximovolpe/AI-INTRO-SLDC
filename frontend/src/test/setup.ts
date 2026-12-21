import '@testing-library/jest-dom/vitest'
import { cleanup, configure } from '@testing-library/react'
import { withNodeMultipart } from './multipartFetch'
import { server } from './server'

let mswFetch: typeof globalThis.fetch | undefined

// The first test of a file renders the whole app while every worker is busy; with the default 1 s, `findBy*` queries
// failed now and then (about one full run in five) although nothing was wrong. Only the waiting time changes, not what
// is asserted.
configure({ asyncUtilTimeout: 3000 })

// Any request without a handler fails the test, so a typo in a URL cannot pass silently.
beforeAll(() => {
  server.listen({ onUnhandledFrame: 'error' })
  mswFetch = globalThis.fetch
  globalThis.fetch = withNodeMultipart(mswFetch)
})

afterEach(() => {
  cleanup()
  server.resetHandlers()
  sessionStorage.clear()
})

afterAll(() => {
  if (mswFetch !== undefined) globalThis.fetch = mswFetch
  server.close()
})
