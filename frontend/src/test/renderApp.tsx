import { render, type RenderResult } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useEffect } from 'react'
import { MemoryRouter, useLocation, type Location } from 'react-router'
import { writeSession } from '../api/session'
import { AuthProvider } from '../auth/AuthContext'
import { AppRoutes } from '../layout/routes'
import { TEST_USERS, tokenFor } from './handlers'

export type TestUserKey = keyof typeof TEST_USERS

/** Stores a valid session for one of the test users, as a successful login would. */
export function signInAs(key: TestUserKey): void {
  const { password: _password, ...user } = TEST_USERS[key]
  writeSession({ token: tokenFor(user.username), expiresAt: Date.now() + 3_600_000, user })
}

/** Reports the router's current location, so tests can assert what the address bar would show. */
function LocationProbe({ onLocation }: { onLocation: (location: Location) => void }) {
  const location = useLocation()
  useEffect(() => {
    onLocation(location)
  }, [location, onLocation])
  return null
}

export type RenderAppResult = RenderResult & {
  user: ReturnType<typeof userEvent.setup>
  /** The address the in-memory router shows now (path, search and hash). */
  currentUrl: () => string
}

/** Renders the whole application at `path` with an in-memory router. */
export function renderApp(path = '/'): RenderAppResult {
  const user = userEvent.setup()
  let latest: Location | null = null
  const onLocation = (location: Location) => {
    latest = location
  }
  const result = render(
    <AuthProvider>
      <MemoryRouter initialEntries={[path]}>
        <AppRoutes />
        <LocationProbe onLocation={onLocation} />
      </MemoryRouter>
    </AuthProvider>,
  )
  const currentUrl = () => {
    const location: Location | null = latest
    return location === null ? path : `${location.pathname}${location.search}${location.hash}`
  }
  return { ...result, user, currentUrl }
}
