import { lazy, type ReactNode } from 'react'
import { Navigate, Route, Routes } from 'react-router'
import type { Role } from '../api/types'
import { LoginPage } from '../auth/LoginPage'
import { RequireRole } from '../auth/RequireRole'
import { useAuth } from '../auth/useAuth'
import { AppShell } from './AppShell'
import { homePathFor, NAV_ITEMS } from './navigation'
import { PlaceholderPage } from './PlaceholderPage'

/** Each screen is its own chunk, loaded when its route is first visited (AppShell shows a loading message meanwhile). */
const EditPartPage = lazy(() => import('../features/catalog/PartForm').then((module) => ({ default: module.EditPartPage })))
const NewPartPage = lazy(() => import('../features/catalog/PartForm').then((module) => ({ default: module.NewPartPage })))
const PartsPage = lazy(() => import('../features/catalog/PartsPage').then((module) => ({ default: module.PartsPage })))
const EditServicePage = lazy(() => import('../features/catalog/ServiceForm').then((module) => ({ default: module.EditServicePage })))
const NewServicePage = lazy(() => import('../features/catalog/ServiceForm').then((module) => ({ default: module.NewServicePage })))
const ServicesPage = lazy(() => import('../features/catalog/ServicesPage').then((module) => ({ default: module.ServicesPage })))
const AuditLogPage = lazy(() => import('../features/audit/AuditLogPage').then((module) => ({ default: module.AuditLogPage })))
const CustomerOrdersPage = lazy(() => import('../features/customer/CustomerOrdersPage').then((module) => ({ default: module.CustomerOrdersPage })))
const MyOrderPage = lazy(() => import('../features/customer/MyOrderPage').then((module) => ({ default: module.MyOrderPage })))
const MyVehiclesPage = lazy(() => import('../features/customer/MyVehiclesPage').then((module) => ({ default: module.MyVehiclesPage })))
const MechanicOrderPage = lazy(() => import('../features/mechanic/MechanicOrderPage').then((module) => ({ default: module.MechanicOrderPage })))
const MyOrdersPage = lazy(() => import('../features/mechanic/MyOrdersPage').then((module) => ({ default: module.MyOrdersPage })))
const CustomerCardPage = lazy(() => import('../features/customers/CustomerCardPage').then((module) => ({ default: module.CustomerCardPage })))
const EditCustomerPage = lazy(() => import('../features/customers/CustomerForm').then((module) => ({ default: module.EditCustomerPage })))
const NewCustomerPage = lazy(() => import('../features/customers/CustomerForm').then((module) => ({ default: module.NewCustomerPage })))
const CustomerListPage = lazy(() => import('../features/customers/CustomerListPage').then((module) => ({ default: module.CustomerListPage })))
const SearchResultsPage = lazy(() => import('../features/search/SearchResultsPage').then((module) => ({ default: module.SearchResultsPage })))
const VehicleCardPage = lazy(() => import('../features/vehicles/VehicleCardPage').then((module) => ({ default: module.VehicleCardPage })))
const EditEmployeePage = lazy(() => import('../features/employees/EmployeeForm').then((module) => ({ default: module.EditEmployeePage })))
const NewEmployeePage = lazy(() => import('../features/employees/EmployeeForm').then((module) => ({ default: module.NewEmployeePage })))
const EmployeeListPage = lazy(() => import('../features/employees/EmployeeListPage').then((module) => ({ default: module.EmployeeListPage })))
const EditVehiclePage = lazy(() => import('../features/vehicles/VehicleForm').then((module) => ({ default: module.EditVehiclePage })))
const NewVehiclePage = lazy(() => import('../features/vehicles/VehicleForm').then((module) => ({ default: module.NewVehiclePage })))
const NewWorkOrderPage = lazy(() => import('../features/workorders/WorkOrderFormPage').then((module) => ({ default: module.NewWorkOrderPage })))
const WorkOrderPage = lazy(() => import('../features/workorders/WorkOrderFormPage').then((module) => ({ default: module.WorkOrderPage })))
const WorkOrderListPage = lazy(() => import('../features/workorders/WorkOrderListPage').then((module) => ({ default: module.WorkOrderListPage })))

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
