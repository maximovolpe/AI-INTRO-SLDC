import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { fetchCurrentUser, login as loginRequest } from '../api/authApi'
import { clearSession, onSessionChange, readSession, writeSession, type Session } from '../api/session'
import { AuthContext, type AuthContextValue } from './useAuth'

/** Browsers fire a timeout immediately when the delay exceeds a signed 32-bit integer. */
const MAX_TIMEOUT_MS = 2_147_483_647

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(() => readSession())

  // The API client clears the session on a 401; following the store keeps every component in step with it.
  useEffect(() => onSessionChange(setSession), [])

  // Sign out when the token expires instead of waiting for the next request to fail.
  useEffect(() => {
    if (session === null) return undefined
    const delay = Math.min(Math.max(session.expiresAt - Date.now(), 0), MAX_TIMEOUT_MS)
    const timer = window.setTimeout(clearSession, delay)
    return () => {
      window.clearTimeout(timer)
    }
  }, [session])

  const login = useCallback(async (username: string, password: string) => {
    const issued = await loginRequest(username, password)
    const user = await fetchCurrentUser(issued.accessToken)
    writeSession({ token: issued.accessToken, expiresAt: Date.now() + issued.expiresIn * 1000, user })
    return user
  }, [])

  const logout = useCallback(() => {
    clearSession()
  }, [])

  const value = useMemo<AuthContextValue>(
    () => ({ user: session?.user ?? null, login, logout }),
    [session, login, logout],
  )

  return <AuthContext value={value}>{children}</AuthContext>
}
