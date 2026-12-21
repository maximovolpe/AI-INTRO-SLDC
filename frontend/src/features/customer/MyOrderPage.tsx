import { useCallback, useState } from 'react'
import { Link, useParams } from 'react-router'
import { LoadedEntity } from '../../layout/LoadedEntity'
import { Pagination } from '../../layout/Pagination'
import { useEntity } from '../../layout/useEntity'
import { usePagedList } from '../../layout/usePagedList'
import { parseId } from '../catalog/catalogSupport'
import { StatusBadge } from '../customers/VisitTimeline'
import { moneyText } from '../workorders/lineItemDraft'
import { formatCents } from '../workorders/money'
import { centsOf } from '../workorders/paymentRules'
import { orderVehicleLabel } from '../workorders/vehicleLabel'
import { getMyOrder, listMyPayments, type CustomerOrderDetail } from './portalApi'
import { TableScroll } from '../../layout/TableScroll'

export const MY_PAYMENTS_PAGE_SIZE = 10

/** JSON numbers drop trailing zeros: 2.00 jobs arrive as 2 and 1.50 litres as 1.5, shown like the staff editor does. */
function quantityText(value: number): string {
  return String(value)
}

function balanceText(order: CustomerOrderDetail): string {
  const outstanding = centsOf(order.outstandingBalance)
  if (outstanding < 0n) return `Overpaid by ${formatCents(-outstanding)}.`
  if (outstanding === 0n) return 'Nothing is outstanding.'
  return `Outstanding balance: ${formatCents(outstanding)}`
}

/** The payments of the order, read-only and paged; the customer variant has no "recorded by". */
function MyPayments({ orderId }: { orderId: number }) {
  const [pageIndex, setPageIndex] = useState(0)
  const loader = useCallback(
    (signal: AbortSignal) => listMyPayments(orderId, { page: pageIndex, size: MY_PAYMENTS_PAGE_SIZE }, signal),
    [orderId, pageIndex],
  )
  const { page, loading, error, reload } = usePagedList(loader, 'Loading the payments failed. Please try again.')

  return (
    <section aria-labelledby="my-payments-title" className="account-panel">
      <h2 id="my-payments-title">Payments</h2>
      {loading && <p role="status">Loading payments...</p>}
      {error !== null && (
        <div role="alert" className="form-error">
          <p>{error}</p>
          <button type="button" onClick={reload}>
            Try again
          </button>
        </div>
      )}
      {page !== null && !loading && page.content.length === 0 && <p>No payments yet.</p>}
      {page !== null && page.content.length > 0 && (
        <TableScroll>
          <table className="data-table" aria-labelledby="my-payments-title">
            <thead>
              <tr>
                <th scope="col">Paid at</th>
                <th scope="col">Amount</th>
              </tr>
            </thead>
            <tbody>
              {page.content.map((payment) => (
                <tr key={payment.id}>
                  <td>
                    <time dateTime={payment.paidAt}>{new Date(payment.paidAt).toLocaleString()}</time>
                  </td>
                  <td>{moneyText(payment.amount)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </TableScroll>
      )}
      {page !== null && page.totalPages > 1 && (
        <Pagination
          pageNumber={pageIndex + 1}
          page={page}
          loading={loading}
          noun={{ one: 'payment', many: 'payments' }}
          onPage={(next) => {
            setPageIndex(next - 1)
          }}
        />
      )}
    </section>
  )
}

function OrderView({ order }: { order: CustomerOrderDetail }) {
  return (
    <>
      <dl className="details">
        <dt>Status</dt>
        <dd>
          <StatusBadge status={order.status} />
        </dd>
        <dt>Vehicle</dt>
        <dd>{orderVehicleLabel(order.vehicle)}</dd>
        <dt>Intake</dt>
        <dd>
          <time dateTime={order.intakeDate}>{new Date(order.intakeDate).toLocaleString()}</time>
        </dd>
        <dt>Complaint</dt>
        <dd>{order.complaint ?? 'None'}</dd>
        <dt>Advisor</dt>
        <dd>{order.advisorName ?? 'None'}</dd>
        <dt>Mechanic</dt>
        <dd>{order.mechanicName ?? 'Not assigned yet'}</dd>
      </dl>

      <section aria-labelledby="my-items-title">
        <h2 id="my-items-title">Services and parts</h2>
        {order.lineItems.length === 0 ? (
          <p>No services or parts yet.</p>
        ) : (
          <TableScroll>
            <table className="data-table" aria-labelledby="my-items-title">
              <thead>
                <tr>
                  <th scope="col">Type</th>
                  <th scope="col">Code</th>
                  <th scope="col">Name</th>
                  <th scope="col">Quantity</th>
                  <th scope="col">Unit price</th>
                  <th scope="col">Line total</th>
                </tr>
              </thead>
              <tbody>
                {order.lineItems.map((line) => (
                  <tr key={line.id}>
                    <td>{line.kind === 'SERVICE' ? 'Service' : 'Part'}</td>
                    <td>{line.code}</td>
                    <td>{line.name}</td>
                    <td>{quantityText(line.quantity)}</td>
                    <td>{moneyText(line.unitPrice)}</td>
                    <td>{moneyText(line.lineTotal)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </TableScroll>
        )}
        <p>
          <strong>Total: {moneyText(order.total)}</strong>
        </p>
        <p>{balanceText(order)}</p>
      </section>

      <MyPayments orderId={order.id} />
    </>
  )
}

/**
 * `/portal/orders/:id` (CUSTOMER): one of the customer's orders, read-only: status, services and parts, total, balance
 * and payments. The customer variant of the API carries no diagnostic notes, and the photo endpoints refuse customers,
 * so neither is requested or shown.
 */
export function MyOrderPage() {
  const id = parseId(useParams().id)
  const state = useEntity(id, getMyOrder, 'Loading the order failed.')
  return (
    <section aria-labelledby="my-order-title" className="page">
      <h1 id="my-order-title">{id === null ? 'Order' : `Order #${String(id)}`}</h1>
      <LoadedEntity id={id} state={state} what="order" back={{ to: '/portal/orders', label: 'Back to my orders' }}>
        {(order) => (
          <>
            <OrderView order={order} />
            <p className="row-actions">
              <Link to="/portal/orders">Back to my orders</Link>
            </p>
          </>
        )}
      </LoadedEntity>
    </section>
  )
}
