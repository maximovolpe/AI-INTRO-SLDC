import { formatCents, lineTotal, orderTotal, parseDecimal, sameDecimal, totalCents } from './money'

/**
 * The fixtures of the backend's `OrderTotalCalculatorTest` (src/test/java/.../domain/money), with the totals it asserts.
 * The preview must give exactly the server's numbers for each of them.
 */
describe('money (mirrors OrderTotalCalculatorTest)', () => {
  it('computes a line total with two decimals', () => {
    expect(lineTotal('2', '50.00')).toBe('100.00')
  })

  it.each([
    ['1.50', '49.99', '74.99'],
    ['0.25', '199.99', '50.00'],
    ['1', '0.005', '0.01'],
    ['1', '0.004', '0.00'],
  ])('rounds the line total %s x %s HALF_UP to %s', (quantity, unitPrice, expected) => {
    expect(lineTotal(quantity, unitPrice)).toBe(expected)
  })

  it('sums mixed service and part lines to the hand-computed total', () => {
    const lines = [
      { quantity: '2', unitPrice: '50.00' },
      { quantity: '1.50', unitPrice: '49.99' },
      { quantity: '3', unitPrice: '12.35' },
      { quantity: '0.25', unitPrice: '199.99' },
    ]
    // 100.00 + 74.99 (74.985) + 37.05 + 50.00 (49.9975)
    expect(orderTotal(lines)).toBe('262.04')
  })

  it('sums the rounded line totals instead of rounding the unrounded sum', () => {
    const third = { quantity: '0.333', unitPrice: '1.00' }
    // each line 0.333 -> 0.33; the unrounded sum 0.999 would give 1.00
    expect(orderTotal([third, third, third])).toBe('0.99')
  })

  it.each([
    ['0.333', '10.00', '3.33'],
    ['0.335', '10.00', '3.35'],
    ['0.3333', '0.15', '0.05'],
    ['0.333', '0.016', '0.01'],
  ])('rounds the thirds-style line %s x %s HALF_UP to %s', (quantity, unitPrice, expected) => {
    expect(lineTotal(quantity, unitPrice)).toBe(expected)
  })

  it('returns 0.00 for no lines', () => {
    expect(orderTotal([])).toBe('0.00')
  })

  it('accepts a zero-priced line', () => {
    expect(orderTotal([{ quantity: '3', unitPrice: '0.00' }])).toBe('0.00')
  })

  it('reproduces the seeded random line sets of the backend test with identical totals', () => {
    // Same seed and same generator calls as `totalEqualsSumOfLineTotalsForSeededRandomLineSets`; the expected numbers were
    // computed by Java's BigDecimal (setScale(2, HALF_UP) per line) on JDK 21 for exactly these 1000 runs.
    const random = new JavaRandom(20261216n)
    const totals: bigint[] = []
    let lineCount = 0
    let firstRun = ''
    for (let run = 0; run < 1000; run++) {
      const size = random.nextIntBetween(0, 12)
      const lines: { quantity: string; unitPrice: string }[] = []
      for (let i = 0; i < size; i++) {
        const quantity = decimalText(random.nextIntBetween(1, 100_000), 3)
        const unitPriceUnits = random.nextIntBetween(0, 2_000_000)
        const unitPrice = decimalText(unitPriceUnits, 2 + random.nextIntBetween(0, 3))
        lines.push({ quantity, unitPrice })
      }
      lineCount += lines.length
      if (run === 0) firstRun = lines.map((line) => `${line.quantity}x${line.unitPrice}`).join(' ')
      const total = totalCents(lines)
      // The total equals the sum of the displayed (rounded) line totals.
      const sumOfLineTotals = lines.reduce((sum, line) => sum + BigInt(lineTotal(line.quantity, line.unitPrice).replace('.', '')), 0n)
      expect(total).toBe(sumOfLineTotals)
      totals.push(total)
    }

    expect(firstRun).toBe('0.550x446.762 36.407x1297.668 73.814x7715.67')
    expect(formatCents(totals[0] ?? -1n)).toBe('617014.39')
    expect(formatCents(totals[1] ?? -1n)).toBe('0.00')
    expect(formatCents(totals[2] ?? -1n)).toBe('2000317.26')
    expect(lineCount).toBe(5471)
    expect(formatCents(totals.reduce((sum, total) => sum + total, 0n))).toBe('1032108232.99')
    expect(formatCents(totals.reduce((sum, total, run) => sum + total * BigInt(run + 1), 0n))).toBe('499949317983.19')
  })
})

describe('money input handling', () => {
  it('reads JSON numbers as the server sends them, including exponent notation', () => {
    expect(lineTotal(2, 49.9)).toBe('99.80')
    expect(lineTotal(1.5, 12.99)).toBe('19.49')
    expect(lineTotal(1e21, 1)).toBe('1000000000000000000000.00')
    expect(lineTotal(1, 5e-3)).toBe('0.01')
  })

  it('rejects text that is not a decimal number', () => {
    for (const value of ['', '.', 'abc', '1,5', '1.2.3', '+', 'e5', Number.NaN, Number.POSITIVE_INFINITY]) {
      expect(parseDecimal(value)).toBeNull()
    }
    expect(() => lineTotal('x', '1.00')).toThrow(RangeError)
  })

  it('rounds negative amounts half away from zero and formats them with a minus sign', () => {
    expect(lineTotal('-1', '0.005')).toBe('-0.01')
    expect(formatCents(-1050n)).toBe('-10.50')
    expect(formatCents(5n)).toBe('0.05')
  })

  it('compares decimals by value, not by text', () => {
    expect(sameDecimal('2', 2)).toBe(true)
    expect(sameDecimal('2.50', 2.5)).toBe(true)
    expect(sameDecimal('2.51', 2.5)).toBe(false)
    expect(sameDecimal('x', 2)).toBe(false)
  })
})

function decimalText(units: number, scale: number): string {
  const digits = String(units).padStart(scale + 1, '0')
  return `${digits.slice(0, digits.length - scale)}.${digits.slice(digits.length - scale)}`
}

/** `java.util.Random` (48-bit LCG) with JDK 17+'s `nextInt(origin, bound)`, so the backend's seeded fixtures can be replayed. */
class JavaRandom {
  private static readonly MULTIPLIER = 0x5deece66dn
  private static readonly MASK = (1n << 48n) - 1n
  private seed: bigint

  constructor(seed: bigint) {
    this.seed = (seed ^ JavaRandom.MULTIPLIER) & JavaRandom.MASK
  }

  private next(bits: number): number {
    this.seed = (this.seed * JavaRandom.MULTIPLIER + 0xbn) & JavaRandom.MASK
    // Java: (int) (seed >>> (48 - bits))
    return Number(BigInt.asIntN(32, this.seed >> BigInt(48 - bits)))
  }

  private nextInt(): number {
    return this.next(32)
  }

  /** `RandomSupport.boundedNextInt` for `origin < bound` with a positive range. */
  nextIntBetween(origin: number, bound: number): number {
    let r = this.nextInt()
    const n = bound - origin
    const m = n - 1
    if ((n & m) === 0) return (r & m) + origin
    let u = r >>> 1
    for (;;) {
      r = u % n
      // Java rejects u when `u + m - r` overflows an int (wraps below zero); without overflow here, compare explicitly.
      if (u + m - r <= 0x7fffffff) return r + origin
      u = this.nextInt() >>> 1
    }
  }
}
