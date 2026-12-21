import type { WorkOrderStatus } from '../../api/types'
import { amountCents, amountValue, centsOf, changedPaymentError, newPaymentError, paymentsEditableIn } from './paymentRules'

const FORMAT_ERROR = 'Enter an amount above 0 with at most two decimals, for example 40.00.'

describe('paymentRules', () => {
  it.each<[string, bigint | null]>([
    ['40', 4000n],
    ['40.1', 4010n],
    ['40.10', 4010n],
    [' 0.01 ', 1n],
    ['9999999999.99', 999999999999n],
    ['0', null],
    ['0.00', null],
    ['-1', null],
    ['+1', null],
    ['0.001', null],
    ['10.555', null],
    ['1e3', null],
    ['12345678901', null],
    ['.5', null],
    ['', null],
    ['abc', null],
  ])('reads %j as %s cents', (text, expected) => {
    expect(amountCents(text)).toBe(expected)
  })

  it('converts server amounts to cents exactly, including negative balances', () => {
    expect(centsOf(40.1)).toBe(4010n)
    expect(centsOf(0.3)).toBe(30n)
    expect(centsOf(-40)).toBe(-4000n)
    expect(centsOf(0)).toBe(0n)
  })

  it('accepts a new payment up to the outstanding balance and never beyond it', () => {
    expect(newPaymentError('0.30', 0.3)).toBeUndefined()
    expect(newPaymentError('60', 60)).toBeUndefined()
    expect(newPaymentError('60.01', 60)).toBe('The amount exceeds the outstanding balance of 60.00.')
    expect(newPaymentError('0.01', 0)).toBe('The amount exceeds the outstanding balance of 0.00.')
    expect(newPaymentError('1', -10)).toBe('The amount exceeds the outstanding balance of -10.00.')
    expect(newPaymentError('0', 60)).toBe(FORMAT_ERROR)
  })

  it('accepts a lower or equal amount for a changed payment even when the order is overpaid', () => {
    // Total 60, one payment of 100: the balance is -40.
    expect(changedPaymentError('90', 100, -40)).toBeUndefined()
    expect(changedPaymentError('60', 100, -40)).toBeUndefined()
    expect(changedPaymentError('100', 100, -40)).toBeUndefined()
    expect(changedPaymentError('100.01', 100, -40)).toBe('The amount may be at most 100.00.')
  })

  it('raises a changed payment only up to the total minus the other payments', () => {
    // Total 100, payments 50 and 30: the balance is 20, so payment 50 may become 70.
    expect(changedPaymentError('70', 50, 20)).toBeUndefined()
    expect(changedPaymentError('70.01', 50, 20)).toBe('The amount may be at most 70.00.')
    expect(changedPaymentError('abc', 50, 20)).toBe(FORMAT_ERROR)
  })

  it('sends the amount as a JSON number', () => {
    expect(amountValue(' 40.10 ')).toBe(40.1)
  })

  it.each<[WorkOrderStatus, boolean]>([
    ['APPOINTMENT', false],
    ['WORK_ORDER', false],
    ['IN_PROGRESS', false],
    ['ON_HOLD', false],
    ['READY', true],
    ['PAID', false],
    ['CLOSED', false],
    ['CANCELLED', false],
  ])('allows payment changes in %s: %s', (status, expected) => {
    expect(paymentsEditableIn(status)).toBe(expected)
  })
})
