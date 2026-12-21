import type { ReactNode } from 'react'
import { Navigate, Route, Routes } from 'react-router'
import type { Role } from '../api/types'
import { LoginPage } from '../auth/LoginPage'
import { RequireRole } from '../auth/RequireRole'
import { useAuth } from '../auth/useAuth'
import { EditPartPage, NewPartPage } from '../features/catalog/PartForm'
import { PartsPage } from '../features/catalog/PartsPage'
import { EditServicePage, NewServicePage } from '../features/catalog/ServiceForm'
import { ServicesPage } from '../features/catalog/ServicesPage'
import { AuditLogPage } from '../features/audit/AuditLogPage'
import { CustomerOrdersPage } from '../features/customer/CustomerOrdersPage'
import { MyOrderPage } from '../features/customer/MyOrderPage'
import { MyVehiclesPage } from '../features/customer/MyVehiclesPage'
import { MechanicOrderPage } from '../features/mechanic/MechanicOrderPage'
import { MyOrdersPage } from '../features/mechanic/MyOrdersPage'
import { CustomerCardPage } from '../features/customers/CustomerCardPage'
import { EditCustomerPage, NewCustomerPage } from '../features/customers/CustomerForm'
import { CustomerListPage } from '../features/customers/CustomerListPage'
import { SearchResultsPage } from '../features/search/SearchResultsPage'
import { VehicleCardPage } from '../features/vehicles/VehicleCardPage'
import { EditEmployeePage, NewEmployeePage } from '../features/employees/EmployeeForm'
import { EmployeeListPage } from '../features/employees/EmployeeListPage'
import { EditVehiclePage, NewVehiclePage } from '../features/vehicles/VehicleForm'
import { NewWorkOrderPage, WorkOrderPage } from '../features/workorders/WorkOrderFormPage'
import { WorkOrderListPage } from '../features/workorders/WorkOrderListPage'
import { AppShell } from './AppShell'
import { homePathFor, NAV_ITEMS } from './navigation'
import { PlaceholderPage } from './PlaceholderPage'

function HomeRedirect() {
  const { user } = useAuth()
  return <Navigate to={user === null ? '/login' : homePathFor(user.role)} replace />
}

function NotFoundPage() {
  return (
    <section aria-labelledby="not-found-title">
      <h1 id="not-found-title">Page not found</h1>
      <p>There is no page at this address.</p>
    </section>
  )
}

/** Screens that exist so far; navigation entries without one show a placeholder until their increment builds it. */
const PAGES: Readonly<Record<string, ReactNode>> = {
  '/work-orders': <WorkOrderListPage />,
  '/customers': <CustomerListPage />,
  '/services': <ServicesPage />,
  '/parts': <PartsPage />,
  '/employees': <EmployeeListPage />,
  '/audit-log': <AuditLogPage />,
  '/mechanic/orders': <MyOrdersPage />,
  '/portal/orders': <CustomerOrdersPage />,
  '/portal/vehicles': <MyVehiclesPage />,
}

/**
 * Personal pages of a mechanic or a customer reached from their lists. Another role has its own equivalent, so it is
 * sent to its start page instead of seeing "Access denied".
 */
const PERSONAL_ROUTES: readonly { path: string; role: Role; element: ReactNode }[] = [
  { path: '/mechanic/orders/:id', role: 'MECHANIC', element: <MechanicOrderPage /> },
  { path: '/portal/orders/:id', role: 'CUSTOMER', element: <MyOrderPage /> },
]

/** ADMIN-only screens reached from a list or the header rather than from the navigation (forms, order page, search). */
const ADMIN_FORM_ROUTES: readonly { path: string; element: ReactNode }[] = [
  { path: '/services/new', element: <NewServicePage /> },
  { path: '/services/:id/edit', element: <EditServicePage /> },
  { path: '/parts/new', element: <NewPartPage /> },
  { path: '/parts/:id/edit', element: <EditPartPage /> },
  { path: '/employees/new', element: <NewEmployeePage /> },
  { path: '/employees/:id/edit', element: <EditEmployeePage /> },
  { path: '/work-orders/new', element: <NewWorkOrderPage /> },
  { path: '/work-orders/:id', element: <WorkOrderPage /> },
  { path: '/search', element: <SearchResultsPage /> },
]

/** Every route except the login needs a session; each navigation entry is also guarded by its roles. */
export function AppRoutes() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route
        element={
          <RequireRole>
            <AppShell />
          </RequireRole>
        }
      >
        <Route index element={<HomeRedirect />} />
        {NAV_ITEMS.map((item) => (
          <Route
            key={item.path}
            path={item.path}
            element={
              <RequireRole roles={item.roles} redirectOthers={!item.roles.includes('ADMIN')}>
                {PAGES[item.path] ?? <PlaceholderPage title={item.label} />}
              </RequireRole>
            }
          />
        ))}
        {PERSONAL_ROUTES.map((route) => (
          <Route
            key={route.path}
            path={route.path}
            element={
              <RequireRole roles={[route.role]} redirectOthers>
                {route.element}
              </RequireRole>
            }
          />
        ))}
        <Route
          path="/customers/new"
          element={
            <RequireRole roles={['ADMIN']}>
              <NewCustomerPage />
            </RequireRole>
          }
        />
        <Route
          path="/customers/:id"
          element={
            <RequireRole roles={['ADMIN']}>
              <CustomerCardPage />
            </RequireRole>
          }
        />
        <Route
          path="/customers/:id/edit"
          element={
            <RequireRole roles={['ADMIN']}>
              <EditCustomerPage />
            </RequireRole>
          }
        />
        <Route
          path="/vehicles/new"
          element={
            <RequireRole roles={['ADMIN']}>
              <NewVehiclePage />
            </RequireRole>
          }
        />
        <Route
          path="/vehicles/:id"
          element={
            <RequireRole roles={['ADMIN']}>
              <VehicleCardPage />
            </RequireRole>
          }
        />
        <Route
          path="/vehicles/:id/edit"
          element={
            <RequireRole roles={['ADMIN']}>
              <EditVehiclePage />
            </RequireRole>
          }
        />
        {ADMIN_FORM_ROUTES.map((route) => (
          <Route
            key={route.path}
            path={route.path}
            element={<RequireRole roles={['ADMIN']}>{route.element}</RequireRole>}
          />
        ))}
        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Routes>
  )
}
