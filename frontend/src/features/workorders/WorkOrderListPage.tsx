import { useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { ApiError } from '../../api/errors'
import type { PageResponse } from '../../api/types'
import { StatusBadge } from '../customers/VisitTimeline'
import { WorkOrderFilters } from './WorkOrderFilters'
import {
  hasFilters,
  NO_FILTERS,
  parseListParams,
  rangeError,
  sortParam,
  toApiFilter,
  toListParams,
  type WorkOrderListState,
  type WorkOrderSort,
} from './workOrderListParams'
import { listWorkOrders, type WorkOrderListItem, type WorkOrderSortField } from './workOrdersApi'
import { TableScroll } from '../../layout/TableScroll'

export const WORK_ORDER_PAGE_SIZE = 20

function formatIntake(iso: string): string {
  const date = new Date(iso)
  return Number.isNaN(date.getTime()) ? iso : date.toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })
}

function vehicleText(vehicle: WorkOrderListItem['vehicle']): string {
  return `${vehicle.make} ${vehicle.model}, ${vehicle.licensePlate}${vehicle.deleted ? ' (deleted)' : ''}`
}

/** Clicking the sorted column reverses it; another column starts with its most useful direction. */
function nextSort(current: WorkOrderSort, field: WorkOrderSortField): WorkOrderSort {
  if (current.field === field) return { field, direction: current.direction === 'asc' ? 'desc' : 'asc' }
  return { field, direction: field === 'status' ? 'asc' : 'desc' }
}

const SORT_LABELS: Readonly<Record<WorkOrderSortField, string>> = {
  intakeDate: 'Intake',
  status: 'Status',
  total: 'Total',
}

interface SortHeaderProps {
  field: WorkOrderSortField
  sort: WorkOrderSort
  onSort: (field: WorkOrderSortField) => void
}

function SortHeader({ field, sort, onSort }: SortHeaderProps) {
  const active = sort.field === field
  const ascending = sort.direction === 'asc'
  return (
    <th
      scope="col"
      className={field === 'total' ? 'numeric' : undefined}
      aria-sort={active ? (ascending ? 'ascending' : 'descending') : 'none'}
    >
      <button
        type="button"
        className="sort-button"
        onClick={() => {
          onSort(field)
        }}
      >
        {SORT_LABELS[field]}
        {active && <span aria-hidden="true">{ascending ? ' ↑' : ' ↓'}</span>}
      </button>
    </th>
  )
}

type LoadResult = { key: string; page: PageResponse<WorkOrderListItem> } | { key: string; error: string }

/**
 * ADMIN table of all work orders, filtered by status, intake date range, mechanic and vehicle, sorted and paged by the
 * server. Filters, page and sort live in the address, so a reload or a shared link shows the same list.
 */
export function WorkOrderListPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const state = parseListParams(searchParams)
  const { filters, page: pageNumber, sort } = state
  const invalidRange = rangeError(filters)
  const [reloadCount, setReloadCount] = useState(0)
  const [result, setResult] = useState<LoadResult | null>(null)
  const [lastPage, setLastPage] = useState<PageResponse<WorkOrderListItem> | null>(null)

  const paramsKey = searchParams.toString()
  const loadKey = `${paramsKey}#${String(reloadCount)}`

  useEffect(() => {
    // An address with From after To (typed or edited by hand) is not sent; the server would refuse it anyway.
    if (invalidRange !== null) return
    const controller = new AbortController()
    const request = parseListParams(new URLSearchParams(paramsKey))
    listWorkOrders(
      toApiFilter(request.filters),
      { page: request.page - 1, size: WORK_ORDER_PAGE_SIZE, sort: sortParam(request.sort) },
      controller.signal,
    ).then(
      (page) => {
        setResult({ key: loadKey, page })
        setLastPage(page)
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
  }, [loadKey, paramsKey, invalidRange])

  function navigate(next: WorkOrderListState) {
    setSearchParams(toListParams(next))
  }

  function sortBy(field: WorkOrderSortField) {
    navigate({ ...state, page: 1, sort: nextSort(sort, field) })
  }

  const current = result !== null && result.key === loadKey ? result : null
  const loading = invalidRange === null && current === null
  const loadError = current !== null && 'error' in current ? current.error : null
  // While the next page loads, the previous one stays visible so the table does not flicker.
  const page = loadError === null && invalidRange === null ? lastPage : null

  return (
    <section aria-labelledby="work-orders-title" className="page">
      <div className="page-header">
        <h1 id="work-orders-title">Work orders</h1>
        <Link to="/work-orders/new" className="button-link">
          New work order
        </Link>
      </div>

      <WorkOrderFilters
        applied={filters}
        onApply={(next) => {
          navigate({ filters: next, page: 1, sort })
        }}
        onClear={() => {
          navigate({ filters: NO_FILTERS, page: 1, sort })
        }}
      />

      {invalidRange !== null && (
        <p role="alert" className="form-error">
          {invalidRange} Change the dates and apply the filters again.
        </p>
      )}
      {loading && <p role="status">Loading work orders...</p>}
      {loadError !== null && (
        <div role="alert" className="form-error">
          <p>{loadError}</p>
          <button
            type="button"
            onClick={() => {
              setReloadCount((count) => count + 1)
            }}
          >
            Try again
          </button>
        </div>
      )}

      {page !== null && !loading && page.content.length === 0 && (
        <p>{hasFilters(filters) ? 'No work orders match these filters.' : 'No work orders yet.'}</p>
      )}

      {page !== null && page.content.length > 0 && (
        <TableScroll>
          <table className="data-table" aria-labelledby="work-orders-title">
            <thead>
              <tr>
                <th scope="col">Order</th>
                <SortHeader field="intakeDate" sort={sort} onSort={sortBy} />
                <SortHeader field="status" sort={sort} onSort={sortBy} />
                <th scope="col">Customer</th>
                <th scope="col">Vehicle</th>
                <th scope="col">Mechanic</th>
                <SortHeader field="total" sort={sort} onSort={sortBy} />
              </tr>
            </thead>
            <tbody>
              {page.content.map((order) => (
                <tr key={order.id}>
                  <td className="nowrap">
                    <Link to={`/work-orders/${String(order.id)}`}>Order #{order.id}</Link>
                  </td>
                  <td className="nowrap">
                    <time dateTime={order.intakeDate}>{formatIntake(order.intakeDate)}</time>
                  </td>
                  <td>
                    <StatusBadge status={order.status} />
                  </td>
                  <td>
                    <Link to={`/customers/${String(order.customer.id)}`}>{order.customer.fullName}</Link>
                    {order.customer.deleted ? ' (deleted)' : ''}
                  </td>
                  <td>
                    <Link to={`/vehicles/${String(order.vehicle.id)}`}>{vehicleText(order.vehicle)}</Link>
                  </td>
                  <td>{order.mechanic?.fullName ?? 'Unassigned'}</td>
                  <td className="numeric">{order.total.toFixed(2)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </TableScroll>
      )}

      {page !== null && (
        <nav aria-label="Pagination" className="pagination">
          <button
            type="button"
            disabled={loading || pageNumber <= 1}
            onClick={() => {
              navigate({ ...state, page: pageNumber - 1 })
            }}
          >
            Previous
          </button>
          <span>
            Page {pageNumber} of {Math.max(page.totalPages, 1)} ({page.totalElements}{' '}
            {page.totalElements === 1 ? 'work order' : 'work orders'})
          </span>
          <button
            type="button"
            disabled={loading || pageNumber >= page.totalPages}
            onClick={() => {
              navigate({ ...state, page: pageNumber + 1 })
            }}
          >
            Next
          </button>
        </nav>
      )}
    </section>
  )
}
