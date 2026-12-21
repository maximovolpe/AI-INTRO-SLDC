import type { PageResponse } from '../../api/types'
import type { Vehicle } from '../vehicles/vehiclesApi'
import type { Customer, Visit } from './customersApi'

/** A live customer as `GET /api/customers` returns it; override any member per test. */
export function aCustomer(overrides: Partial<Customer> = {}): Customer {
  const id = overrides.id ?? 1
  return {
    id,
    fullName: `Customer ${String(id)}`,
    phone: `+3725550${String(id).padStart(3, '0')}`,
    email: `customer${String(id)}@example.com`,
    deleted: false,
    deletedAt: null,
    createdAt: '2026-12-01T10:00:00Z',
    account: null,
    ...overrides,
  }
}

/** One page of a list in the backend's `PageResponse` shape. */
export function pageOf<T>(content: T[], page: number, size: number, totalElements: number): PageResponse<T> {
  return { content, page, size, totalElements, totalPages: Math.ceil(totalElements / size) }
}

/** A live vehicle as `GET /api/vehicles` returns it; override any member per test. */
export function aVehicle(overrides: Partial<Vehicle> = {}): Vehicle {
  const id = overrides.id ?? 1
  return {
    id,
    customerId: 1,
    make: 'Toyota',
    model: 'Corolla',
    modelYear: 2018,
    vin: `JTDBR32E30000${String(id).padStart(4, '0')}`,
    licensePlate: `ABC-${String(id).padStart(3, '0')}`,
    mileage: 120000,
    color: null,
    deleted: false,
    deletedAt: null,
    ...overrides,
  }
}

/** A work order as `GET /api/customers/{id}/work-orders` returns it (the members the card reads). */
export function aVisit(overrides: Partial<Visit> = {}): Visit {
  const id = overrides.id ?? 1
  return {
    id,
    status: 'CLOSED',
    complaint: `Complaint ${String(id)}`,
    intakeDate: '2026-12-01T09:00:00Z',
    vehicle: {
      id: 1,
      make: 'Toyota',
      model: 'Corolla',
      modelYear: 2018,
      vin: 'JTDBR32E300000001',
      licensePlate: 'ABC-001',
      deleted: false,
    },
    total: 89.9,
    ...overrides,
  }
}
