import { CATALOG_LIMITS } from './catalogApi'

// Client-side mirrors of the server's Bean Validation rules; the server decides in the end, these save a round trip.
const CODE_PATTERN = /^[A-Za-z0-9._/-]+$/
/** `@Digits(integer = 10, fraction = 2)`: more than two decimals is rejected by the server, so it is here too. */
const MONEY_PATTERN = /^\d{1,10}(\.\d{1,2})?$/
/** `@Digits(integer = 4, fraction = 2)` and greater than zero. */
const HOURS_PATTERN = /^\d{1,4}(\.\d{1,2})?$/

export function validateCode(value: string, what: string): string | undefined {
  const code = value.trim()
  if (code === '') return `Enter the ${what}.`
  if (code.length > CATALOG_LIMITS.code) return `Use at most ${String(CATALOG_LIMITS.code)} characters.`
  if (!CODE_PATTERN.test(code)) return 'Use only letters, digits and . _ / - (no spaces).'
  return undefined
}

export function validateName(value: string): string | undefined {
  const name = value.trim()
  if (name === '') return 'Enter the name.'
  if (name.length > CATALOG_LIMITS.name) return `Use at most ${String(CATALOG_LIMITS.name)} characters.`
  return undefined
}

/** A non-negative amount with at most two decimals, e.g. `49.90`. */
export function validateMoney(value: string): string | undefined {
  return MONEY_PATTERN.test(value.trim()) ? undefined : 'Enter an amount of 0 or more with at most two decimals, e.g. 49.90.'
}

export function validateHours(value: string): string | undefined {
  const hours = value.trim()
  return HOURS_PATTERN.test(hours) && Number(hours) > 0
    ? undefined
    : 'Enter hours greater than 0 with at most two decimals, e.g. 1.5.'
}

/** Money and hours as the server returns them (JSON numbers), with exactly two decimals; never recomputed. */
export function formatAmount(value: number): string {
  return value.toFixed(2)
}

export function parseId(raw: string | undefined): number | null {
  if (raw === undefined || !/^\d+$/.test(raw)) return null
  const id = Number(raw)
  return Number.isSafeInteger(id) && id > 0 ? id : null
}

/** A notice handed over through the navigation state after a save. */
export function noticeFrom(state: unknown): string | null {
  if (typeof state === 'object' && state !== null && 'notice' in state && typeof state.notice === 'string') {
    return state.notice
  }
  return null
}

/** `?active=true|false` in the address; anything else means every entry. */
export function activeFilterFrom(params: URLSearchParams): boolean | undefined {
  const raw = params.get('active')
  if (raw === 'true') return true
  if (raw === 'false') return false
  return undefined
}

/** Whether any field of a form has a message. */
export function hasErrors(errors: Readonly<Record<string, string | undefined>>): boolean {
  return Object.keys(errors).some((field) => errors[field] !== undefined)
}
