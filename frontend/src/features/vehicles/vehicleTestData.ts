import type { VehicleOrder } from './vehiclesApi'

/** A work order as `GET /api/vehicles/{id}/work-orders` returns it to an ADMIN (the members the card reads). */
export function aVehicleOrder(overrides: Partial<VehicleOrder> = {}): VehicleOrder {
  const id = overrides.id ?? 1
  return {
    id,
    status: 'CLOSED',
    complaint: `Complaint ${String(id)}`,
    intakeDate: '2026-12-01T09:00:00Z',
    customer: { id: 1, fullName: 'Ann Smith', deleted: false },
    total: 89.9,
    ...overrides,
  }
}

/** A PNG signature followed by padding: enough for the client, which never decodes the image. */
export function aPngFile(name = 'car.png', size = 64): File {
  const bytes = new Uint8Array(size)
  bytes.set([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a])
  return new File([bytes], name, { type: 'image/png' })
}

let objectUrlCount = 0

/**
 * jsdom has no `URL.createObjectURL`; the card needs it to show the photo it downloaded with the bearer token. Each call
 * returns a new `blob:` URL so a test can see that the image was replaced.
 */
export function stubObjectUrls(): void {
  objectUrlCount = 0
  Object.defineProperty(URL, 'createObjectURL', {
    configurable: true,
    writable: true,
    value: () => {
      objectUrlCount += 1
      return `blob:photo-${String(objectUrlCount)}`
    },
  })
  Object.defineProperty(URL, 'revokeObjectURL', { configurable: true, writable: true, value: () => undefined })
}
