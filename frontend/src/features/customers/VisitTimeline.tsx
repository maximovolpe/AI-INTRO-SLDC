import { useEffect, useState } from 'react'
import { ApiError } from '../../api/errors'
import type { PageResponse, WorkOrderStatus } from '../../api/types'
import { STATUS_LABELS } from '../workorders/statusLabels'
import { listCustomerVisits, type Visit } from './customersApi'

export const TIMELINE_PAGE_SIZE = 10

/** Newest intake first; the server's default too, but the card does not rely on a default. */
const TIMELINE_SORT = 'intakeDate,desc'

/** The status of an order as a labelled badge; the class lets each status have its own colour. */
export function StatusBadge({ status }: { status: WorkOrderStatus }) {
  return <span className={`status-badge status-${status.toLowerCase().replace(/_/g, '-')}`}>{STATUS_LABELS[status]}</span>
}

function formatIntake(iso: string): string {
  const date = new Date(iso)
  return Number.isNaN(date.getTime()) ? iso : date.toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })
}

function vehicleLabel(vehicle: Visit['vehicle']): string {
  const name = [vehicle.make, vehicle.model, vehicle.modelYear === null ? null : `(${String(vehicle.modelYear)})`]
    .filter((part) => part !== null)
    .join(' ')
  return `${name}, ${vehicle.licensePlate}${vehicle.deleted ? ' (deleted)' : ''}`
}

type LoadResult = { key: string; page: PageResponse<Visit> } | { key: string; error: string }

/**
 * The customer's visits (work orders placed under them), newest first, one server page at a time. Orders stay listed
 * after the customer or a vehicle was soft-deleted, because the history endpoint includes them.
 */
export function VisitTimeline({ customerId }: { customerId: number }) {
  // Zero-based, as the server counts pages.
  const [pageIndex, setPageIndex] = useState(0)
  const [reloadCount, setReloadCount] = useState(0)
  const [result, setResult] = useState<LoadResult | null>(null)

  const loadKey = `${String(customerId)}:${String(pageIndex)}:${String(reloadCount)}`

  useEffect(() => {
    const controller = new AbortController()
    listCustomerVisits(customerId, { page: pageIndex, size: TIMELINE_PAGE_SIZE, sort: TIMELINE_SORT }, controller.signal).then(
      (page) => {
        setResult({ key: loadKey, page })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({
          key: loadKey,
          error: error instanceof ApiError ? error.message : 'Loading the visits failed. Please try again.',
        })
      },
    )
    return () => {
      controller.abort()
    }
  }, [customerId, pageIndex, loadKey])

  const current = result !== null && result.key === loadKey ? result : null

  let content
  if (current === null) {
    content = <p role="status">Loading visits...</p>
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
  } else if (current.page.totalElements === 0) {
    content = <p>No visits yet.</p>
  } else {
    const { page } = current
    content = (
      <>
        <ol className="timeline" aria-labelledby="visits-title">
          {page.content.map((visit) => (
            <li key={visit.id} className="timeline-entry">
              <div className="timeline-heading">
                <time dateTime={visit.intakeDate}>{formatIntake(visit.intakeDate)}</time>
                <StatusBadge status={visit.status} />
                <span>Order #{visit.id}</span>
              </div>
              <p>{vehicleLabel(visit.vehicle)}</p>
              <p>{visit.complaint}</p>
              <p>Total: {visit.total.toFixed(2)}</p>
            </li>
          ))}
        </ol>
        <nav aria-label="Visit pages" className="pagination">
          <button
            type="button"
            disabled={pageIndex <= 0}
            onClick={() => {
              setPageIndex((index) => index - 1)
            }}
          >
            Newer
          </button>
          <span>
            Page {pageIndex + 1} of {Math.max(page.totalPages, 1)} ({page.totalElements}{' '}
            {page.totalElements === 1 ? 'visit' : 'visits'})
          </span>
          <button
            type="button"
            disabled={pageIndex + 1 >= page.totalPages}
            onClick={() => {
              setPageIndex((index) => index + 1)
            }}
          >
            Older
          </button>
        </nav>
      </>
    )
  }

  return (
    <section aria-labelledby="visits-title">
      <h2 id="visits-title">Visits</h2>
      {content}
    </section>
  )
}
