import { useCallback } from 'react'
import { Link, useSearchParams } from 'react-router'
import { WORK_ORDER_STATUSES, type WorkOrderStatus } from '../../api/types'
import { Pagination } from '../../layout/Pagination'
import { pageNumberFrom, usePagedList } from '../../layout/usePagedList'
import { StatusBadge } from '../customers/VisitTimeline'
import { STATUS_LABELS } from '../workorders/statusLabels'
import { orderVehicleLabel } from '../workorders/vehicleLabel'
import { listWorkOrders } from '../workorders/workOrdersApi'
import { TableScroll } from '../../layout/TableScroll'

export const MY_ORDERS_PAGE_SIZE = 20

/** Newest intake first, as the ADMIN table starts. */
const MY_ORDERS_SORT = 'intakeDate,desc'

function statusFrom(params: URLSearchParams): WorkOrderStatus | undefined {
  const raw = params.get('status')
  return WORK_ORDER_STATUSES.find((status) => status === raw)
}

/**
 * `/mechanic/orders` (MECHANIC): the orders assigned to the signed-in mechanic. The server narrows `GET /api/work-orders`
 * to them (a filter can only narrow further), so no mechanic filter is offered or sent. No totals, no payments and no
 * customer links: those belong to the front desk.
 */
export function MyOrdersPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const pageNumber = pageNumberFrom(searchParams)
  const status = statusFrom(searchParams)

  const loader = useCallback(
    (signal: AbortSignal) =>
      listWorkOrders({ status }, { page: pageNumber - 1, size: MY_ORDERS_PAGE_SIZE, sort: MY_ORDERS_SORT }, signal),
    [status, pageNumber],
  )
  const { page, loading, error, reload } = usePagedList(loader, 'Loading your work orders failed. Please try again.')

  function updateAddress(nextPage: number, nextStatus: WorkOrderStatus | undefined) {
    const params: Record<string, string> = {}
    if (nextStatus !== undefined) params.status = nextStatus
    if (nextPage > 1) params.page = String(nextPage)
    setSearchParams(params)
  }

  return (
    <section aria-labelledby="my-orders-title" className="page">
      <div className="page-header">
        <h1 id="my-orders-title">My work orders</h1>
      </div>
      <div className="filter-bar">
        <label htmlFor="my-orders-status">Status</label>
        <select
          id="my-orders-status"
          value={status ?? ''}
          onChange={(event) => {
            updateAddress(1, WORK_ORDER_STATUSES.find((value) => value === event.target.value))
          }}
        >
          <option value="">Any</option>
          {WORK_ORDER_STATUSES.map((value) => (
            <option key={value} value={value}>
              {STATUS_LABELS[value]}
            </option>
          ))}
        </select>
      </div>

      {loading && <p role="status">Loading your work orders...</p>}
      {error !== null && (
        <div role="alert" className="form-error">
          <p>{error}</p>
          <button type="button" onClick={reload}>
            Try again
          </button>
        </div>
      )}
      {page !== null && !loading && page.content.length === 0 && (
        <p>{status === undefined ? 'No work orders are assigned to you.' : 'No assigned work orders have this status.'}</p>
      )}
      {page !== null && page.content.length > 0 && (
        <>
          <TableScroll>
            <table className="data-table" aria-labelledby="my-orders-title">
              <thead>
                <tr>
                  <th scope="col">Order</th>
                  <th scope="col">Intake</th>
                  <th scope="col">Status</th>
                  <th scope="col">Vehicle</th>
                  <th scope="col">Customer</th>
                  <th scope="col">Complaint</th>
                </tr>
              </thead>
              <tbody>
                {page.content.map((order) => (
                  <tr key={order.id}>
                    <td>
                      <Link to={`/mechanic/orders/${String(order.id)}`}>Order #{order.id}</Link>
                    </td>
                    <td>
                      <time dateTime={order.intakeDate}>{new Date(order.intakeDate).toLocaleString()}</time>
                    </td>
                    <td>
                      <StatusBadge status={order.status} />
                    </td>
                    <td>{orderVehicleLabel(order.vehicle)}</td>
                    <td>{order.customer.fullName}</td>
                    <td>{order.complaint}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </TableScroll>
          {page.totalPages > 1 && (
            <Pagination
              pageNumber={pageNumber}
              page={page}
              loading={loading}
              noun={{ one: 'work order', many: 'work orders' }}
              onPage={(next) => {
                updateAddress(next, status)
              }}
            />
          )}
        </>
      )}
    </section>
  )
}
