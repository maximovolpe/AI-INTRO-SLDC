import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router'
import { ApiError } from '../../api/errors'
import type { PageResponse } from '../../api/types'
import { listVehicles, type Vehicle } from '../vehicles/vehiclesApi'
import { CustomerAccountPanel } from './CustomerAccountPanel'
import { getCustomer, type Customer } from './customersApi'
import { VisitTimeline } from './VisitTimeline'

/** The server's maximum page size; a customer with more vehicles than this is told that the list is cut. */
export const CARD_VEHICLE_LIMIT = 100

function parseId(raw: string | undefined): number | null {
  if (raw === undefined || !/^\d+$/.test(raw)) return null
  const id = Number(raw)
  return Number.isSafeInteger(id) && id > 0 ? id : null
}

function errorMessage(error: unknown, fallback: string): string {
  return error instanceof ApiError ? error.message : fallback
}

function formatInstant(iso: string): string {
  const date = new Date(iso)
  return Number.isNaN(date.getTime()) ? iso : date.toLocaleDateString(undefined, { dateStyle: 'medium' })
}

type VehiclesResult = { key: string; page: PageResponse<Vehicle> } | { key: string; error: string }

/** The vehicles the customer owns now, each linking to its vehicle card; a live customer can get a new one. */
function CustomerVehicles({ customerId, canAdd }: { customerId: number; canAdd: boolean }) {
  const [reloadCount, setReloadCount] = useState(0)
  const [result, setResult] = useState<VehiclesResult | null>(null)
  const loadKey = `${String(customerId)}:${String(reloadCount)}`

  useEffect(() => {
    const controller = new AbortController()
    listVehicles({ customerId }, { page: 0, size: CARD_VEHICLE_LIMIT, sort: 'id' }, controller.signal).then(
      (page) => {
        setResult({ key: loadKey, page })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({ key: loadKey, error: errorMessage(error, 'Loading the vehicles failed. Please try again.') })
      },
    )
    return () => {
      controller.abort()
    }
  }, [customerId, loadKey])

  const current = result !== null && result.key === loadKey ? result : null

  let content
  if (current === null) {
    content = <p role="status">Loading vehicles...</p>
  } else if ('error' in current) {
    content = (
      <div role="alert" className="form-error">
        <p>{current.error}</p>
        <button
          type="button"
          onClick={() => {
            setReloadCount((count) => count + 1)
          }}
        >
          Try again
        </button>
      </div>
    )
  } else if (current.page.content.length === 0) {
    content = <p>No vehicles.</p>
  } else {
    const { page } = current
    content = (
      <>
        <ul className="vehicle-list" aria-labelledby="vehicles-title">
          {page.content.map((vehicle) => (
            <li key={vehicle.id}>
              <Link to={`/vehicles/${String(vehicle.id)}`}>
                {vehicle.make} {vehicle.model}
                {vehicle.modelYear === null ? '' : ` (${String(vehicle.modelYear)})`}
              </Link>{' '}
              <span>
                {vehicle.licensePlate}, VIN {vehicle.vin}, {vehicle.mileage} km
              </span>
            </li>
          ))}
        </ul>
        {page.totalElements > page.content.length && (
          <p>
            Showing {page.content.length} of {page.totalElements} vehicles.
          </p>
        )}
      </>
    )
  }

  return (
    <section aria-labelledby="vehicles-title">
      <div className="page-header">
        <h2 id="vehicles-title">Vehicles</h2>
        {canAdd && (
          <Link to={`/vehicles/new?customerId=${String(customerId)}`} className="button-link">
            Add vehicle
          </Link>
        )}
      </div>
      {content}
    </section>
  )
}

type CustomerResult = { id: number; customer: Customer } | { id: number; error: string }

/**
 * ADMIN card of one customer: details, the vehicles they own now and the visit timeline. A soft-deleted customer is
 * still shown (with a banner), because their history stays readable.
 */
export function CustomerCardPage() {
  const id = parseId(useParams().id)
  const [result, setResult] = useState<CustomerResult | null>(null)

  useEffect(() => {
    if (id === null) return
    const controller = new AbortController()
    getCustomer(id, controller.signal).then(
      (customer) => {
        setResult({ id, customer })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({ id, error: errorMessage(error, 'Loading the customer failed.') })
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
      message = <p role="status">Loading customer...</p>
    } else if ('error' in current) {
      message = (
        <p role="alert" className="form-error">
          {current.error}
        </p>
      )
    }
    return (
      <section aria-labelledby="customer-card-title" className="page">
        <h1 id="customer-card-title">Customer</h1>
        {message}
        <Link to="/customers">Back to customers</Link>
      </section>
    )
  }

  const { customer } = current
  return (
    <section aria-labelledby="customer-card-title" className="page">
      <div className="page-header">
        <h1 id="customer-card-title">{customer.fullName}</h1>
        {!customer.deleted && (
          <Link to={`/customers/${String(customer.id)}/edit`} className="button-link">
            Edit
          </Link>
        )}
      </div>

      {customer.deleted && (
        <p role="alert" className="deleted-banner">
          This customer was deleted
          {customer.deletedAt === null ? '' : ` on ${formatInstant(customer.deletedAt)}`}. Their vehicles were deleted
          with them; the visit history stays readable.
        </p>
      )}

      <dl className="details">
        <dt>Phone</dt>
        <dd>{customer.phone}</dd>
        <dt>Email</dt>
        <dd>{customer.email ?? '-'}</dd>
        <dt>Customer since</dt>
        <dd>
          <time dateTime={customer.createdAt}>{formatInstant(customer.createdAt)}</time>
        </dd>
      </dl>

      {/* The login lives in its own panel, which keeps its state current after create, enable and disable. */}
      <CustomerAccountPanel key={customer.id} customer={customer} />
      <CustomerVehicles customerId={customer.id} canAdd={!customer.deleted} />
      <VisitTimeline customerId={customer.id} />

      <Link to="/customers">Back to customers</Link>
    </section>
  )
}
