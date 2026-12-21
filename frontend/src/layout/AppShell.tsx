import { Suspense } from 'react'
import { NavLink, Outlet } from 'react-router'
import { useAuth } from '../auth/useAuth'
import { SearchBox } from '../features/search/SearchBox'
import { navItemsFor, ROLE_LABELS } from './navigation'

/** Header with the role's navigation and the signed-in user; pages render in `<main>`. */
export function AppShell() {
  const { user, logout } = useAuth()
  if (user === null) return null

  return (
    <div className="app-shell">
      <a className="skip-link" href="#main-content">
        Skip to main content
      </a>
      <header className="app-header">
        <span className="app-brand">Car Repair Station</span>
        <nav aria-label="Main">
          <ul>
            {navItemsFor(user.role).map((item) => (
              <li key={item.path}>
                <NavLink to={item.path}>{item.label}</NavLink>
              </li>
            ))}
          </ul>
        </nav>
        {/* GET /api/search is ADMIN only (Assumption 19); the other roles get no box. */}
        {user.role === 'ADMIN' && <SearchBox />}
        <div className="app-user">
          <span>
            {user.username} ({ROLE_LABELS[user.role]})
          </span>
          <button type="button" onClick={logout}>
            Sign out
          </button>
        </div>
      </header>
      {/* tabIndex -1 lets the skip link move keyboard focus here without adding a tab stop. */}
      <main id="main-content" className="app-main" tabIndex={-1}>
        <Suspense fallback={<p role="status">Loading...</p>}>
          <Outlet />
        </Suspense>
      </main>
    </div>
  )
}
