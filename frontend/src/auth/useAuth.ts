import { createContext, useContext } from 'react'
import type { CurrentUser } from '../api/session'

export interface AuthContextValue {
  /** The signed-in caller, or `null` when signed out or the session expired or was rejected with a 401. */
  user: CurrentUser | null
  /** Signs in and stores the session; rejects with the `ApiError` of the failed call. */
  login: (username: string, password: string) => Promise<CurrentUser>
  logout: () => void
}

export const AuthContext = createContext<AuthContextValue | null>(null)

export function useAuth(): AuthContextValue {
  const value = useContext(AuthContext)
  if (value === null) throw new Error('useAuth must be used inside <AuthProvider>')
  return value
}
