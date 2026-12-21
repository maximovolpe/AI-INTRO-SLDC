import type { ReactNode } from 'react'
import { Link, Navigate, useLocation } from 'react-router'
import type { Role } from '../api/types'
import { useAuth } from './useAuth'

interface RequireRoleProps {
  /** Roles allowed to see `children`; omitted means any signed-in user. */
  roles?: readonly Role[]
  /**
   * `true` sends a signed-in user of another role to their own start page instead of showing "Access denied". Used for
   * the personal pages of a mechanic or a customer, where another role simply has its own equivalent.
   */
  redirectOthers?: boolean
  children: ReactNode
}

/**
 * Sends anonymous visitors to the login (remembering where they wanted to go) and blocks other roles. This only shapes
 * the UI: the backend enforces every rule again and answers 403 regardless of what is shown here.
 */
export function RequireRole({ roles, redirectOthers = false, children }: RequireRoleProps) {
  const { user } = useAuth()
  const location = useLocation()

  if (user === null) {
    return <Navigate to="/login" replace state={{ from: `${location.pathname}${location.search}` }} />
  }
  if (roles !== undefined && !roles.includes(user.role)) {
    // The index route sends every role to its own start page.
    if (redirectOthers) return <Navigate to="/" replace />
    return (
      <section role="alert" aria-labelledby="access-denied-title">
        <h1 id="access-denied-title">Access denied</h1>
        <p>Your role does not give access to this page.</p>
        <Link to="/">Go to your start page</Link>
      </section>
    )
  }
  return children
}
