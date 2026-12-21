import type { Role } from '../api/types'

export interface NavItem {
  path: string
  label: string
  roles: readonly Role[]
}

/**
 * Navigation per role, mirroring what the backend allows (RbacMatrixIT): customers, the price list, employees and the
 * audit log are ADMIN only; a mechanic works on assigned orders; a customer sees only their own vehicles and orders.
 * The first entry of a role is its start page.
 */
export const NAV_ITEMS: readonly NavItem[] = [
  { path: '/work-orders', label: 'Work orders', roles: ['ADMIN'] },
  { path: '/customers', label: 'Customers', roles: ['ADMIN'] },
  { path: '/services', label: 'Services', roles: ['ADMIN'] },
  { path: '/parts', label: 'Parts', roles: ['ADMIN'] },
  { path: '/employees', label: 'Employees', roles: ['ADMIN'] },
  { path: '/audit-log', label: 'Audit log', roles: ['ADMIN'] },
  { path: '/mechanic/orders', label: 'My work orders', roles: ['MECHANIC'] },
  { path: '/portal/orders', label: 'My orders', roles: ['CUSTOMER'] },
  { path: '/portal/vehicles', label: 'My vehicles', roles: ['CUSTOMER'] },
]

export function navItemsFor(role: Role): NavItem[] {
  return NAV_ITEMS.filter((item) => item.roles.includes(role))
}

export function homePathFor(role: Role): string {
  return navItemsFor(role)[0]?.path ?? '/'
}

export const ROLE_LABELS: Record<Role, string> = {
  ADMIN: 'Administrator',
  MECHANIC: 'Mechanic',
  CUSTOMER: 'Customer',
}
