import { http, HttpResponse } from 'msw'
import { server } from '../../test/server'
import { pageOf } from '../customers/customerTestData'
import type { CustomerLineItem, CustomerOrder, CustomerOrderDetail, CustomerPayment } from './portalApi'

/** The customer id of the `customer` test login (`TEST_USERS.customer`). */
export const OWN_CUSTOMER_ID = 7

/** An order as `GET /api/customers/{id}/work-orders` returns it to its customer. */
export function aCustomerOrder(overrides: Partial<CustomerOrder> = {}): CustomerOrder {
  const id = overrides.id ?? 1
  return {
    id,
    status: 'IN_PROGRESS',
    complaint: `Complaint ${String(id)}`,
    intakeDate: '2026-12-01T09:00:00Z',
    customer: { id: OWN_CUSTOMER_ID, fullName: 'Carla Diaz', deleted: false },
    vehicle: {
      id: 9,
      make: 'Seat',
      model: 'Ibiza',
      modelYear: 2020,
      vin: 'VSSZZZ6JZLR000009',
      licensePlate: 'CAR-009',
      deleted: false,
    },
    advisorName: 'Ada Admin',
    mechanicName: 'Mike Brown',
    total: 120.5,
    startedAt: '2026-12-01T10:00:00Z',
    readyAt: null,
    createdAt: '2026-12-01T09:00:00Z',
    ...overrides,
  }
}

export function aCustomerLineItem(overrides: Partial<CustomerLineItem> = {}): CustomerLineItem {
  const id = overrides.id ?? 1
  return {
    id,
    kind: 'SERVICE',
    code: 'OIL',
    name: 'Oil change',
    quantity: 1,
    unitPrice: 49.9,
    lineTotal: 49.9,
    performerName: 'Mike Brown',
    performedAt: '2026-12-01T10:00:00Z',
    ...overrides,
  }
}

/** The customer variant of the order detail: no `diagnosticNotes` member at all, as the server sends it. */
export function aCustomerOrderDetail(overrides: Partial<CustomerOrderDetail> = {}): CustomerOrderDetail {
  const total = overrides.total ?? 0
  return {
    ...aCustomerOrder({ id: 31 }),
    lineItems: [],
    total,
    outstandingBalance: total,
    ...overrides,
  }
}

export function aCustomerPayment(overrides: Partial<CustomerPayment> = {}): CustomerPayment {
  const id = overrides.id ?? 1
  return { id, amount: 50, paidAt: '2026-12-02T15:00:00Z', ...overrides }
}

/** The CUSTOMER start page ("My orders") answered with an empty list. */
export function serveEmptyCustomerOrders(): void {
  server.use(http.get('/api/customers/:id/work-orders', () => HttpResponse.json(pageOf([], 0, 10, 0))))
}
