import type { WorkOrderStatus } from '../../api/types'
import { formatCents, lineTotalCents } from './money'

/**
 * Client checks for payments, mirroring `PaymentRequest` and `domain/money/PaymentRules`. They are a convenience only:
 * the server repeats every check under the order lock and its 409 is what counts. Amounts are compared in integer cents,
 * never in floating point. Pure functions, no React.
 */

/** `PaymentRequest.amount`: `@Digits(integer = 10, fraction = 2)`, above zero; no sign, no exponent. */
const AMOUNT_PATTERN = /^(\d{1,10})(?:\.(\d{1,2}))?$/

/** Payments can be recorded, changed and removed only while the order is Ready (`isPaymentEditable`). */
export function paymentsEditableIn(status: WorkOrderStatus): boolean {
  return status === 'READY'
}

/** The typed amount in cents, or `null` when it is not a positive amount with at most 10 + 2 digits. */
export function amountCents(text: string): bigint | null {
  const match = AMOUNT_PATTERN.exec(text.trim())
  if (match === null) return null
  const [, whole = '0', fraction = ''] = match
  const cents = BigInt(whole) * 100n + BigInt(fraction.padEnd(2, '0'))
  return cents > 0n ? cents : null
}

/** A server amount (a JSON number such as `40.1` or `-10`) in cents. */
export function centsOf(value: number): bigint {
  return lineTotalCents(value, 1)
}

const FORMAT_ERROR = 'Enter an amount above 0 with at most two decimals, for example 40.00.'

/** A new payment may not exceed the outstanding balance, so the balance never goes below zero. */
export function newPaymentError(text: string, outstandingBalance: number): string | undefined {
  const cents = amountCents(text)
  if (cents === null) return FORMAT_ERROR
  const outstanding = centsOf(outstandingBalance)
  if (cents > outstanding) {
    return `The amount exceeds the outstanding balance of ${formatCents(outstanding)}.`
  }
  return undefined
}

/**
 * A changed payment: a lower (or the same) amount is always accepted, also on an overpaid order; a higher one only up to
 * the total minus the other payments, which is the current amount plus the outstanding balance.
 */
export function changedPaymentError(text: string, currentAmount: number, outstandingBalance: number): string | undefined {
  const cents = amountCents(text)
  if (cents === null) return FORMAT_ERROR
  const current = centsOf(currentAmount)
  const limit = current + centsOf(outstandingBalance)
  if (cents > current && cents > limit) {
    return `The amount may be at most ${formatCents(limit > current ? limit : current)}.`
  }
  return undefined
}

/** The amount as the JSON number the server expects; only called for text that passed `amountCents`. */
export function amountValue(text: string): number {
  return Number(text.trim())
}
