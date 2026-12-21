import type { VisitVehicle } from '../customers/customersApi'

/** "Toyota Corolla (2018), ABC-004" plus "(deleted)" for a soft-deleted vehicle, as the order views name a vehicle. */
export function orderVehicleLabel(vehicle: VisitVehicle): string {
  const name = [vehicle.make, vehicle.model, vehicle.modelYear === null ? null : `(${String(vehicle.modelYear)})`]
    .filter((part) => part !== null)
    .join(' ')
  return `${name}, ${vehicle.licensePlate}${vehicle.deleted ? ' (deleted)' : ''}`
}
