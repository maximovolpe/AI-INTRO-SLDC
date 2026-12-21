import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { ApiError } from '../../api/errors'
import type { PageResponse } from '../../api/types'
import { StatusBadge } from '../customers/VisitTimeline'
import { listVehicleOrders, type VehicleOrder } from './vehiclesApi'
import { TableScroll } from '../../layout/TableScroll'

export const HISTORY_PAGE_SIZE = 10

const HISTORY_SORT = 'intakeDate,desc'

function formatIntake(iso: string): string {
  const date = new Date(iso)
  return Number.isNaN(date.getTime()) ? iso : date.toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })
}

type LoadResult = { key: string; page: PageResponse<VehicleOrder> } | { key: string; error: string }

/**
 * Every work order of the vehicle, newest first, one server page at a time. Each row shows the customer the order was
 * placed under, which after an ownership transfer can be a previous owner.
 */
export function VehicleHistory({ vehicleId }: { vehicleId: number }) {
  const [pageIndex, setPageIndex] = useState(0)
  const [reloadCount, setReloadCount] = useState(0)
  const [result, setResult] = useState<LoadResult | null>(null)
  const loadKey = `${String(vehicleId)}:${String(pageIndex)}:${String(reloadCount)}`

  useEffect(() => {
    const controller = new AbortController()
    listVehicleOrders(vehicleId, { page: pageIndex, size: HISTORY_PAGE_SIZE, sort: HISTORY_SORT }, controller.signal).then(
      (page) => {
        setResult({ key: loadKey, page })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({
          key: loadKey,
          error: error instanceof ApiError ? error.message : 'Loading the work orders failed. Please try again.',
        })
      },
    )
    return () => {
      controller.abort()
    }
  }, [vehicleId, pageIndex, loadKey])

  const current = result !== null && result.key === loadKey ? result : null

  let content
  if (current === null) {
    content = <p role="status">Loading work orders...</p>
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
    content = <p>No work orders yet.</p>
  } else {
    const { page } = current
    content = (
      <>
        <TableScroll>
          <table className="data-table" aria-labelledby="history-title">
            <thead>
              <tr>
                <th scope="col">Order</th>
                <th scope="col">Intake</th>
                <th scope="col">Status</th>
                <th scope="col">Customer</th>
                <th scope="col">Complaint</th>
                <th scope="col" className="numeric">
                  Total
                </th>
              </tr>
            </thead>
            <tbody>
              {page.content.map((order) => (
                <tr key={order.id}>
                  <td>
                    <Link to={`/work-orders/${String(order.id)}`}>Order #{order.id}</Link>
                  </td>
                  <td>
                    <time dateTime={order.intakeDate}>{formatIntake(order.intakeDate)}</time>
                  </td>
                  <td>
                    <StatusBadge status={order.status} />
                  </td>
                  <td>
                    <Link to={`/customers/${String(order.customer.id)}`}>{order.customer.fullName}</Link>
                    {order.customer.deleted ? ' (deleted)' : ''}
                  </td>
                  <td>{order.complaint}</td>
                  <td className="numeric">{order.total.toFixed(2)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </TableScroll>
        <nav aria-label="Work order pages" className="pagination">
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
            {page.totalElements === 1 ? 'work order' : 'work orders'})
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
    <section aria-labelledby="history-title">
      <h2 id="history-title">Work order history</h2>
      {content}
    </section>
  )
}
