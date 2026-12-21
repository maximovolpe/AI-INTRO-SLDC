/**
 * Exact decimal arithmetic for the live-total preview, mirroring the server's `OrderTotalCalculator`: each line total is
 * `quantity x unitPrice` rounded HALF_UP to cents, and the order total is the sum of the rounded line totals. Values are
 * held as integers (`bigint` units of 10^-scale), so no binary floating-point rounding can make the preview differ from
 * the server. The preview is never the value of record: the server's total replaces it after every save.
 */

/** A decimal number as `units x 10^-scale`, for example 12.35 = { units: 1235n, scale: 2 }. */
interface Decimal {
  units: bigint
  scale: number
}

const DECIMAL_PATTERN = /^([+-]?)(\d*)(?:\.(\d*))?(?:e([+-]?\d+))?$/i

function pow10(exponent: number): bigint {
  return 10n ** BigInt(exponent)
}

/**
 * Reads a plain decimal string (`"12.35"`, `"-0.5"`, `"3"`) or a JSON number (the server sends money as numbers such as
 * `49.9`; `String` of a number may use exponent notation, which is accepted too). Returns `null` for anything else.
 */
export function parseDecimal(value: string | number): Decimal | null {
  if (typeof value === 'number' && !Number.isFinite(value)) return null
  const text = typeof value === 'number' ? String(value) : value.trim()
  const match = DECIMAL_PATTERN.exec(text)
  if (match === null) return null
  const [, sign = '', integer = '', fraction = '', exponentText] = match
  if (integer === '' && fraction === '') return null
  let units = BigInt(`${integer}${fraction}` === '' ? '0' : `${integer}${fraction}`)
  let scale = fraction.length - (exponentText === undefined ? 0 : Number(exponentText))
  if (scale < 0) {
    units *= pow10(-scale)
    scale = 0
  }
  return { units: sign === '-' ? -units : units, scale }
}

/** Rounds `units x 10^-scale` to cents, half away from zero (Java's `RoundingMode.HALF_UP`). */
function toCentsHalfUp({ units, scale }: Decimal): bigint {
  if (scale <= 2) return units * pow10(2 - scale)
  const divisor = pow10(scale - 2)
  const magnitude = units < 0n ? -units : units
  let cents = magnitude / divisor
  if ((magnitude % divisor) * 2n >= divisor) cents += 1n
  return units < 0n ? -cents : cents
}

function decimalOf(value: string | number, what: string): Decimal {
  const decimal = parseDecimal(value)
  if (decimal === null) throw new RangeError(`${what} is not a decimal number: ${String(value)}`)
  return decimal
}

/** `quantity x unitPrice` in cents, rounded HALF_UP; throws a `RangeError` for a value that is not a number. */
export function lineTotalCents(quantity: string | number, unitPrice: string | number): bigint {
  const q = decimalOf(quantity, 'Quantity')
  const p = decimalOf(unitPrice, 'Unit price')
  return toCentsHalfUp({ units: q.units * p.units, scale: q.scale + p.scale })
}

/** The sum of the rounded line totals, in cents; `0n` for no lines. */
export function totalCents(lines: readonly { quantity: string | number; unitPrice: string | number }[]): bigint {
  return lines.reduce((sum, line) => sum + lineTotalCents(line.quantity, line.unitPrice), 0n)
}

/** Cents as the server writes money: two decimals, a leading minus for negative amounts (`-10.50`). */
export function formatCents(cents: bigint): string {
  const magnitude = cents < 0n ? -cents : cents
  const whole = String(magnitude / 100n)
  const fraction = String(magnitude % 100n).padStart(2, '0')
  return `${cents < 0n ? '-' : ''}${whole}.${fraction}`
}

/** The line total as text with two decimals, as the server would compute it. */
export function lineTotal(quantity: string | number, unitPrice: string | number): string {
  return formatCents(lineTotalCents(quantity, unitPrice))
}

/** The order total as text with two decimals, as the server would compute it. */
export function orderTotal(lines: readonly { quantity: string | number; unitPrice: string | number }[]): string {
  return formatCents(totalCents(lines))
}

/** Whether two decimal values are numerically equal (`"2"` and `2.00`); `false` when either is not a number. */
export function sameDecimal(a: string | number, b: string | number): boolean {
  const x = parseDecimal(a)
  const y = parseDecimal(b)
  if (x === null || y === null) return false
  const scale = Math.max(x.scale, y.scale)
  return x.units * pow10(scale - x.scale) === y.units * pow10(scale - y.scale)
}
