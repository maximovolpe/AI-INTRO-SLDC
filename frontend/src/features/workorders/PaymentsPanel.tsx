import { useCallback, useState, type SubmitEvent } from 'react'
import { ApiError } from '../../api/errors'
import { Pagination } from '../../layout/Pagination'
import { errorMessage, usePagedList } from '../../layout/usePagedList'
import { moneyText } from './lineItemDraft'
import { formatCents } from './money'
import { amountValue, centsOf, changedPaymentError, newPaymentError, paymentsEditableIn } from './paymentRules'
import { ReasonDialog } from './ReasonDialog'
import { deletePayment, listPayments, recordPayment, updatePayment, type Payment, type PaymentChange, type WorkOrderDetail } from './workOrdersApi'
import { TableScroll } from '../../layout/TableScroll'

export const PAYMENTS_PAGE_SIZE = 10

/** An amount has at most 10 integer digits and 2 decimals (13 characters); a little slack for surrounding spaces. */
const AMOUNT_INPUT_MAX = 16

interface PaymentsPanelProps {
  order: WorkOrderDetail
  /** Called with the order of every successful change, which carries the new outstanding balance. */
  onChanged: (order: WorkOrderDetail) => void
}

interface Editing {
  paymentId: number
  text: string
  error?: string
}

function balanceText(order: WorkOrderDetail): string {
  const outstanding = centsOf(order.outstandingBalance)
  if (outstanding < 0n) {
    return `Overpaid by ${formatCents(-outstanding)}. Lower or delete a payment before the order can be marked as paid.`
  }
  if (outstanding === 0n) return 'Nothing is outstanding.'
  return `Remaining balance: ${formatCents(outstanding)}`
}

/**
 * The payments of an order (ADMIN): the paginated list newest first, the remaining balance, and while the order is Ready
 * forms to record, change and remove payments. The client blocks an amount the server would refuse (overpayment on
 * create, raising beyond the total) for convenience; the server's 409 is still shown when it decides otherwise.
 */
export function PaymentsPanel({ order, onChanged }: PaymentsPanelProps) {
  const [pageIndex, setPageIndex] = useState(0)
  const [amount, setAmount] = useState('')
  const [amountError, setAmountError] = useState<string | undefined>(undefined)
  const [editing, setEditing] = useState<Editing | null>(null)
  const [deleting, setDeleting] = useState<Payment | null>(null)
  const [busy, setBusy] = useState(false)
  const [problem, setProblem] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  const orderId = order.id
  const loader = useCallback(
    (signal: AbortSignal) => listPayments(orderId, { page: pageIndex, size: PAYMENTS_PAGE_SIZE }, signal),
    [orderId, pageIndex],
  )
  const { page, loading, error, reload } = usePagedList(loader, 'Loading the payments failed. Please try again.')
  const editable = paymentsEditableIn(order.status)
  const outstanding = centsOf(order.outstandingBalance)

  function applied(change: PaymentChange, text: string) {
    setNotice(`${text} ${balanceText(change.order)}`)
    setProblem(null)
    onChanged(change.order)
    reload()
  }

  async function record(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const found = newPaymentError(amount, order.outstandingBalance)
    setAmountError(found)
    setNotice(null)
    setProblem(null)
    if (found !== undefined) return
    setBusy(true)
    try {
      const change = await recordPayment(order.id, amountValue(amount))
      setAmount('')
      applied(change, `A payment of ${moneyText(change.payment.amount)} was recorded.`)
    } catch (failure) {
      if (failure instanceof ApiError) setAmountError(failure.fieldError('amount'))
      setProblem(errorMessage(failure, 'Recording the payment failed. Please try again.'))
    } finally {
      setBusy(false)
    }
  }

  async function saveChange(payment: Payment, state: Editing) {
    const found = changedPaymentError(state.text, payment.amount, order.outstandingBalance)
    setNotice(null)
    setProblem(null)
    if (found !== undefined) {
      setEditing({ ...state, error: found })
      return
    }
    setBusy(true)
    try {
      const change = await updatePayment(order.id, payment.id, amountValue(state.text))
      setEditing(null)
      applied(change, `The payment was changed to ${moneyText(change.payment.amount)}.`)
    } catch (failure) {
      setEditing({ ...state, error: failure instanceof ApiError ? failure.fieldError('amount') : undefined })
      setProblem(errorMessage(failure, 'Changing the payment failed. Please try again.'))
    } finally {
      setBusy(false)
    }
  }

  async function remove(payment: Payment, reason: string) {
    setBusy(true)
    setNotice(null)
    setProblem(null)
    try {
      const change = await deletePayment(order.id, payment.id, reason)
      setDeleting(null)
      // The removed payment may have been the only one on the last page.
      if (page !== null && page.content.length === 1 && pageIndex > 0) setPageIndex(pageIndex - 1)
      applied(change, `The payment of ${moneyText(payment.amount)} was deleted.`)
    } catch (failure) {
      setProblem(errorMessage(failure, 'Deleting the payment failed. Please try again.'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <section aria-labelledby="payments-title" className="account-panel">
      <h2 id="payments-title">Payments</h2>
      <p>Total of the order: {moneyText(order.total)}</p>
      <p className={outstanding < 0n ? 'form-error' : undefined}>{balanceText(order)}</p>
      {!editable && <p>Payments can be recorded, changed or deleted only while the order is Ready.</p>}

      {notice !== null && <p className="notice">{notice}</p>}
      {problem !== null && deleting === null && (
        <p role="alert" className="form-error">
          {problem}
        </p>
      )}

      {editable && (
        <form
          className="entity-form"
          aria-label="Record payment"
          noValidate
          onSubmit={(event) => {
            void record(event)
          }}
        >
          <div className="form-field">
            <label htmlFor="payment-amount">Amount</label>
            <input
              id="payment-amount"
              inputMode="decimal"
              maxLength={AMOUNT_INPUT_MAX}
              value={amount}
              disabled={outstanding <= 0n}
              aria-invalid={amountError !== undefined}
              aria-describedby={amountError === undefined ? 'payment-amount-hint' : 'payment-amount-hint payment-amount-error'}
              onChange={(event) => {
                setAmount(event.target.value)
              }}
            />
            <span id="payment-amount-hint" className="field-hint">
              At most the outstanding balance ({formatCents(outstanding > 0n ? outstanding : 0n)}).
            </span>
            {amountError !== undefined && (
              <p id="payment-amount-error" className="field-error">
                {amountError}
              </p>
            )}
          </div>
          <div className="form-actions">
            <button type="submit" disabled={busy || outstanding <= 0n}>
              Record payment
            </button>
          </div>
        </form>
      )}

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
          <table className="data-table" aria-labelledby="payments-title">
            <thead>
              <tr>
                <th scope="col">Paid at</th>
                <th scope="col" className="numeric">
                  Amount
                </th>
                <th scope="col">Recorded by</th>
                {editable && <th scope="col">Actions</th>}
              </tr>
            </thead>
            <tbody>
              {page.content.map((payment) => {
                const edit = editing !== null && editing.paymentId === payment.id ? editing : null
                const inputId = `payment-${String(payment.id)}-amount`
                return (
                  <tr key={payment.id}>
                    <td>
                      <time dateTime={payment.paidAt}>{new Date(payment.paidAt).toLocaleString()}</time>
                    </td>
                    <td className="numeric">
                      {edit === null ? (
                        moneyText(payment.amount)
                      ) : (
                        <>
                          <label htmlFor={inputId} className="visually-hidden">
                            New amount of payment {payment.id}
                          </label>
                          <input
                            id={inputId}
                            inputMode="decimal"
                            maxLength={AMOUNT_INPUT_MAX}
                            value={edit.text}
                            aria-invalid={edit.error !== undefined}
                            aria-describedby={edit.error === undefined ? undefined : `${inputId}-error`}
                            onChange={(event) => {
                              setEditing({ paymentId: payment.id, text: event.target.value })
                            }}
                          />
                          {edit.error !== undefined && (
                            <p id={`${inputId}-error`} className="field-error">
                              {edit.error}
                            </p>
                          )}
                        </>
                      )}
                    </td>
                    <td>{payment.recordedBy}</td>
                    {editable && (
                      <td className="row-actions">
                        {edit === null ? (
                          <>
                            <button
                              type="button"
                              disabled={busy || deleting !== null}
                              aria-label={`Change payment ${String(payment.id)}`}
                              onClick={() => {
                                setNotice(null)
                                setProblem(null)
                                setEditing({ paymentId: payment.id, text: moneyText(payment.amount) })
                              }}
                            >
                              Change
                            </button>
                            <button
                              type="button"
                              className="button-danger"
                              disabled={busy || deleting !== null}
                              aria-label={`Delete payment ${String(payment.id)}`}
                              onClick={() => {
                                setNotice(null)
                                setProblem(null)
                                setEditing(null)
                                setDeleting(payment)
                              }}
                            >
                              Delete
                            </button>
                          </>
                        ) : (
                          <>
                            <button
                              type="button"
                              disabled={busy}
                              onClick={() => {
                                void saveChange(payment, edit)
                              }}
                            >
                              Save amount
                            </button>
                            <button
                              type="button"
                              disabled={busy}
                              onClick={() => {
                                setEditing(null)
                                setProblem(null)
                              }}
                            >
                              Keep amount
                            </button>
                          </>
                        )}
                      </td>
                    )}
                  </tr>
                )
              })}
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
          onPage={(target) => {
            setEditing(null)
            setPageIndex(target - 1)
          }}
        />
      )}

      {deleting !== null && (
        <ReasonDialog
          title="Delete payment?"
          description={`The payment of ${moneyText(deleting.amount)} is removed and the balance grows by that amount. The reason is recorded in the audit log.`}
          confirmLabel="Delete payment"
          busy={busy}
          error={problem}
          onConfirm={(reason) => {
            void remove(deleting, reason)
          }}
          onCancel={() => {
            setDeleting(null)
            setProblem(null)
          }}
        />
      )}
    </section>
  )
}
