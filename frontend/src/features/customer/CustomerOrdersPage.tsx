import { useCallback } from 'react'
import { Link, useSearchParams } from 'react-router'
import { useAuth } from '../../auth/useAuth'
import { Pagination } from '../../layout/Pagination'
import { pageNumberFrom, usePagedList } from '../../layout/usePagedList'
import { StatusBadge } from '../customers/VisitTimeline'
import { moneyText } from '../workorders/lineItemDraft'
import { orderVehicleLabel } from '../workorders/vehicleLabel'
import { listMyOrders } from './portalApi'
import { TableScroll } from '../../layout/TableScroll'

export const MY_ORDERS_PAGE_SIZE = 10

const MY_ORDERS_SORT = 'intakeDate,desc'

/** Shown when a CUSTOMER login carries no customer id (the server would answer every request with 403). */
export function NoCustomerRecord() {
  return (
    <p role="alert" className="form-error">
      Your login is not linked to a customer record. Please contact the service station.
    </p>
  )
}

function OrderList({ customerId }: { customerId: number }) {
  const [searchParams, setSearchParams] = useSearchParams()
  const pageNumber = pageNumberFrom(searchParams)

  const loader = useCallback(
    (signal: AbortSignal) =>
      listMyOrders(customerId, { page: pageNumber - 1, size: MY_ORDERS_PAGE_SIZE, sort: MY_ORDERS_SORT }, signal),
    [customerId, pageNumber],
  )
  const { page, loading, error, reload } = usePagedList(loader, 'Loading your orders failed. Please try again.')
  // The server already lists only orders placed under this customer; the client repeats that rule as a safety net.
  const orders = page === null ? [] : page.content.filter((order) => order.customer.id === customerId)

  return (
    <>
      {loading && <p role="status">Loading your orders...</p>}
      {error !== null && (
        <div role="alert" className="form-error">
          <p>{error}</p>
          <button type="button" onClick={reload}>
            Try again
          </button>
        </div>
      )}
      {page !== null && !loading && orders.length === 0 && <p>You have no orders yet.</p>}
      {page !== null && orders.length > 0 && (
        <TableScroll>
          <table className="data-table" aria-labelledby="customer-orders-title">
            <thead>
              <tr>
                <th scope="col">Order</th>
                <th scope="col">Intake</th>
                <th scope="col">Status</th>
                <th scope="col">Vehicle</th>
                <th scope="col">Total</th>
              </tr>
            </thead>
            <tbody>
              {orders.map((order) => (
                <tr key={order.id}>
                  <td>
                    <Link to={`/portal/orders/${String(order.id)}`}>Order #{order.id}</Link>
                  </td>
                  <td>
                    <time dateTime={order.intakeDate}>{new Date(order.intakeDate).toLocaleString()}</time>
                  </td>
                  <td>
                    <StatusBadge status={order.status} />
                  </td>
                  <td>{orderVehicleLabel(order.vehicle)}</td>
                  <td>{moneyText(order.total)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </TableScroll>
      )}
      {page !== null && page.totalPages > 1 && (
        <Pagination
          pageNumber={pageNumber}
          page={page}
          loading={loading}
          noun={{ one: 'order', many: 'orders' }}
          onPage={(next) => {
            setSearchParams(next > 1 ? { page: String(next) } : {})
          }}
        />
      )}
    </>
  )
}

/** `/portal/orders` (CUSTOMER): the orders placed under the signed-in customer, newest first, read-only. */
export function CustomerOrdersPage() {
  const { user } = useAuth()
  const customerId = user?.customerId ?? null
  return (
    <section aria-labelledby="customer-orders-title" className="page">
      <div className="page-header">
        <h1 id="customer-orders-title">My orders</h1>
      </div>
      {customerId === null ? <NoCustomerRecord /> : <OrderList customerId={customerId} />}
    </section>
  )
}
