import { http, HttpResponse } from 'msw'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import type {
  LineItem,
  MechanicOption,
  PartOption,
  VehicleCandidate,
  WorkOrderDetail,
  WorkOrderListItem,
} from './workOrdersApi'

/** A work order as `GET /api/work-orders` returns it to an ADMIN (the members the table reads). */
export function aWorkOrder(overrides: Partial<WorkOrderListItem> = {}): WorkOrderListItem {
  const id = overrides.id ?? 1
  return {
    id,
    status: 'IN_PROGRESS',
    complaint: `Complaint ${String(id)}`,
    intakeDate: '2026-12-01T09:00:00Z',
    customer: { id: 1, fullName: 'Ann Smith', deleted: false },
    vehicle: {
      id: 4,
      make: 'Toyota',
      model: 'Corolla',
      modelYear: 2018,
      vin: 'JTDBR32E300000004',
      licensePlate: 'ABC-004',
      deleted: false,
    },
    mechanic: { id: 2, fullName: 'Mike Brown' },
    total: 120.5,
    ...overrides,
  }
}

export function aMechanic(overrides: Partial<MechanicOption> = {}): MechanicOption {
  const id = overrides.id ?? 2
  return { id, fullName: `Mechanic ${String(id)}`, active: true, ...overrides }
}

export function aVehicleCandidate(overrides: Partial<VehicleCandidate> = {}): VehicleCandidate {
  const id = overrides.id ?? 4
  return {
    id,
    customerId: 1,
    ownerName: 'Ann Smith',
    make: 'Toyota',
    model: 'Corolla',
    modelYear: 2018,
    vin: `JTDBR32E30000${String(id).padStart(4, '0')}`,
    licensePlate: `ABC-${String(id).padStart(3, '0')}`,
    ...overrides,
  }
}

/** The calls of the ADMIN start page (work order table and its mechanic filter) answered with empty lists. */
export function serveEmptyWorkOrderList(): void {
  server.use(
    http.get('/api/work-orders', () => HttpResponse.json(pageOf([], 0, 20, 0))),
    http.get('/api/employees', () => HttpResponse.json(pageOf([], 0, 100, 0))),
  )
}

/** A line as the order detail carries it to staff; override any member per test. */
export function aLineItem(overrides: Partial<LineItem> = {}): LineItem {
  const id = overrides.id ?? 1
  return {
    id,
    kind: 'SERVICE',
    serviceId: 1,
    partId: null,
    code: 'OIL',
    name: 'Oil change',
    quantity: 1,
    unitPrice: 49.9,
    lineTotal: 49.9,
    performer: { id: 1, fullName: 'Ada Admin' },
    performedAt: '2026-12-01T10:00:00Z',
    ...overrides,
  }
}

/** An order detail as `GET /api/work-orders/{id}` returns it to an ADMIN; override any member per test. */
export function aWorkOrderDetail(overrides: Partial<WorkOrderDetail> = {}): WorkOrderDetail {
  const id = overrides.id ?? 31
  const total = overrides.total ?? 0
  return {
    id,
    status: 'APPOINTMENT',
    complaint: 'Brakes squeak',
    intakeDate: '2026-12-01T09:00:00Z',
    customer: { id: 1, fullName: 'Ann Smith', deleted: false },
    vehicle: {
      id: 4,
      make: 'Toyota',
      model: 'Corolla',
      modelYear: 2018,
      vin: 'JTDBR32E300000004',
      licensePlate: 'ABC-004',
      deleted: false,
    },
    advisor: { id: 1, fullName: 'Ada Admin' },
    mechanic: null,
    diagnosticNotes: null,
    lineItems: [],
    total,
    outstandingBalance: total,
    startedAt: null,
    readyAt: null,
    createdAt: '2026-12-01T09:00:00Z',
    ...overrides,
  }
}

/** A part as both staff roles may receive it (no purchase price). */
export function aPartOption(overrides: Partial<PartOption> = {}): PartOption {
  const id = overrides.id ?? 5
  return { id, sku: `PRT-${String(id).padStart(3, '0')}`, name: `Part ${String(id)}`, salePrice: 12.99, active: true, ...overrides }
}

/** The status actions and payments of the order page answered with nothing possible and no payments. */
export function serveNoWorkflow(): void {
  server.use(
    http.get('/api/work-orders/:id/allowed-transitions', () => HttpResponse.json([])),
    http.get('/api/work-orders/:id/payments', () => HttpResponse.json(pageOf([], 0, 10, 0))),
  )
}
