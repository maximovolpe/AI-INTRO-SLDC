import { useEffect, useState } from 'react'
import { Link, useLocation, useParams } from 'react-router'
import { ApiError } from '../../api/errors'
import { PhotoUpload, VehiclePhoto } from './PhotoUpload'
import { loadOwner, parseId, type Owner } from './vehicleSupport'
import { VehicleHistory } from './VehicleHistory'
import { getVehicle, type Vehicle } from './vehiclesApi'

type CardResult = { id: number; vehicle: Vehicle; owner: Owner & { deleted: boolean } } | { id: number; error: string }

function noticeFrom(state: unknown): string | null {
  if (typeof state !== 'object' || state === null || !('notice' in state)) return null
  return typeof state.notice === 'string' ? state.notice : null
}

function formatInstant(iso: string): string {
  const date = new Date(iso)
  return Number.isNaN(date.getTime()) ? iso : date.toLocaleDateString(undefined, { dateStyle: 'medium' })
}

/**
 * ADMIN card of one vehicle: details with the current owner and mileage, the photo (with upload), and the full work
 * order history. A soft-deleted vehicle is still shown, read-only, because its history stays readable.
 */
export function VehicleCardPage() {
  const id = parseId(useParams().id)
  const notice = noticeFrom(useLocation().state)
  const [result, setResult] = useState<CardResult | null>(null)
  const [photoVersion, setPhotoVersion] = useState(0)

  useEffect(() => {
    if (id === null) return
    const controller = new AbortController()
    getVehicle(id, controller.signal)
      .then(async (vehicle) => ({ vehicle, owner: await loadOwner(vehicle.customerId, controller.signal) }))
      .then(
        ({ vehicle, owner }) => {
          setResult({ id, vehicle, owner })
        },
        (error: unknown) => {
          if (controller.signal.aborted) return
          setResult({ id, error: error instanceof ApiError ? error.message : 'Loading the vehicle failed.' })
        },
      )
    return () => {
      controller.abort()
    }
  }, [id])

  const current = result !== null && result.id === id ? result : null

  if (id === null || current === null || 'error' in current) {
    let message
    if (id === null) {
      message = <p role="alert">The requested item was not found.</p>
    } else if (current === null) {
      message = <p role="status">Loading vehicle...</p>
    } else if ('error' in current) {
      message = (
        <p role="alert" className="form-error">
          {current.error}
        </p>
      )
    }
    return (
      <section aria-labelledby="vehicle-card-title" className="page">
        <h1 id="vehicle-card-title">Vehicle</h1>
        {message}
        <Link to="/customers">Back to customers</Link>
      </section>
    )
  }

  const { vehicle, owner } = current
  const title = `${vehicle.make} ${vehicle.model}${vehicle.modelYear === null ? '' : ` (${String(vehicle.modelYear)})`}`

  return (
    <section aria-labelledby="vehicle-card-title" className="page">
      <div className="page-header">
        <h1 id="vehicle-card-title">{title}</h1>
        {!vehicle.deleted && (
          <Link to={`/vehicles/${String(vehicle.id)}/edit`} className="button-link">
            Edit
          </Link>
        )}
      </div>

      {notice !== null && <p className="notice">{notice}</p>}

      {vehicle.deleted && (
        <p role="alert" className="deleted-banner">
          This vehicle was deleted
          {vehicle.deletedAt === null ? '' : ` on ${formatInstant(vehicle.deletedAt)}`}. Its work order history stays
          readable.
        </p>
      )}

      <dl className="details">
        <dt>Owner</dt>
        <dd>
          <Link to={`/customers/${String(owner.id)}`}>{owner.fullName}</Link>
          {owner.deleted ? ' (deleted)' : ''}
        </dd>
        <dt>VIN</dt>
        <dd>{vehicle.vin}</dd>
        <dt>License plate</dt>
        <dd>{vehicle.licensePlate}</dd>
        <dt>Model year</dt>
        <dd>{vehicle.modelYear ?? '-'}</dd>
        <dt>Mileage</dt>
        <dd>{vehicle.mileage} km</dd>
        <dt>Colour</dt>
        <dd>{vehicle.color ?? '-'}</dd>
      </dl>

      <section aria-labelledby="photo-title">
        <h2 id="photo-title">Photo</h2>
        <VehiclePhoto vehicleId={vehicle.id} description={`Photo of ${title}`} version={photoVersion} />
        {!vehicle.deleted && (
          <PhotoUpload
            vehicleId={vehicle.id}
            onUploaded={() => {
              setPhotoVersion((version) => version + 1)
            }}
          />
        )}
      </section>

      <VehicleHistory vehicleId={vehicle.id} />

      <Link to={`/customers/${String(owner.id)}`}>Back to {owner.fullName}</Link>
    </section>
  )
}
