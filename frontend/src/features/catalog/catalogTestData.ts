import type { Part, RepairService } from './catalogApi'

/** An active service as `GET /api/services` returns it; override any member per test. */
export function aService(overrides: Partial<RepairService> = {}): RepairService {
  const id = overrides.id ?? 1
  return {
    id,
    code: `SVC-${String(id).padStart(3, '0')}`,
    name: `Service ${String(id)}`,
    standardHours: 1.5,
    price: 89.9,
    active: true,
    ...overrides,
  }
}

/** An active part as `GET /api/parts` returns it to an ADMIN; override any member per test. */
export function aPart(overrides: Partial<Part> = {}): Part {
  const id = overrides.id ?? 1
  return {
    id,
    sku: `PRT-${String(id).padStart(3, '0')}`,
    name: `Part ${String(id)}`,
    purchasePrice: 12.5,
    salePrice: 19.9,
    active: true,
    ...overrides,
  }
}
