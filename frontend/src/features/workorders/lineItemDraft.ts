import type { Role, WorkOrderStatus } from '../../api/types'
import { formatCents, lineTotalCents, sameDecimal } from './money'
import type { LineItem, LineItemCreateRequest, LineItemKind, LineItemUpdateRequest } from './workOrdersApi'

/**
 * The editable copy of an order's line items. Quantities and prices are kept as the text the user typed; the preview
 * total is computed from it with `money.ts`, and only a save turns it into requests. Pure functions, no React.
 */
export interface DraftLine {
  /** Stable React key; `line-<id>` for a saved line, `new-<n>` for an added one. */
  key: string
  /** `null` until the line is saved. */
  lineId: number | null
  kind: LineItemKind
  /** The service or part id of the price list. */
  catalogId: number
  code: string
  name: string
  quantity: string
  unitPrice: string
  /** The saved quantity and price (saved line) or the price-list price (new line); a different `unitPrice` is an override. */
  savedQuantity: string | null
  basePrice: string
}

export interface Draft {
  lines: DraftLine[]
  /** Saved lines the user removed; deleted on save. */
  removedLineIds: number[]
  nextKey: number
}

/** Statuses in which an ADMIN may change line items (`WorkOrderStateMachine.isLineItemEditable`). */
const ADMIN_EDITABLE: readonly WorkOrderStatus[] = ['APPOINTMENT', 'WORK_ORDER', 'IN_PROGRESS', 'ON_HOLD']

/** Statuses in which the assigned MECHANIC may change line items (`isLineItemEditableBy`). */
const MECHANIC_EDITABLE: readonly WorkOrderStatus[] = ['IN_PROGRESS', 'ON_HOLD']

/** Mirrors `WorkOrderStateMachine.isLineItemEditableBy(role, status)`; the server decides in the end. */
export function lineItemsEditableBy(role: Role, status: WorkOrderStatus): boolean {
  if (role === 'ADMIN') return ADMIN_EDITABLE.includes(status)
  if (role === 'MECHANIC') return MECHANIC_EDITABLE.includes(status)
  return false
}

/** Only an ADMIN may override the price-list price of a line. */
export function canOverridePrice(role: Role): boolean {
  return role === 'ADMIN'
}

/** Money as the server writes it: two decimals. */
export function moneyText(value: number): string {
  return value.toFixed(2)
}

export function draftFrom(lines: readonly LineItem[]): Draft {
  return {
    lines: lines.map((line) => {
      const catalogId = (line.kind === 'SERVICE' ? line.serviceId : line.partId) ?? 0
      return {
        key: `line-${String(line.id)}`,
        lineId: line.id,
        kind: line.kind,
        catalogId,
        code: line.code,
        name: line.name,
        quantity: quantityText(line.quantity),
        unitPrice: moneyText(line.unitPrice),
        savedQuantity: quantityText(line.quantity),
        basePrice: moneyText(line.unitPrice),
      }
    }),
    removedLineIds: [],
    nextKey: 1,
  }
}

function quantityText(quantity: number): string {
  // JSON numbers drop trailing zeros: the server's 2.00 jobs arrive as 2 and 1.50 litres as 1.5.
  return String(quantity)
}

export interface NewLine {
  kind: LineItemKind
  catalogId: number
  code: string
  name: string
  price: number
}

/** Adds a price-list entry as a new line: one job for a service, a quantity of 1 for a part (the user can change it). */
export function addLine(draft: Draft, entry: NewLine): Draft {
  const line: DraftLine = {
    key: `new-${String(draft.nextKey)}`,
    lineId: null,
    kind: entry.kind,
    catalogId: entry.catalogId,
    code: entry.code,
    name: entry.name,
    quantity: '1',
    unitPrice: moneyText(entry.price),
    savedQuantity: null,
    basePrice: moneyText(entry.price),
  }
  return { ...draft, lines: [...draft.lines, line], nextKey: draft.nextKey + 1 }
}

export function changeLine(draft: Draft, key: string, change: Partial<Pick<DraftLine, 'quantity' | 'unitPrice'>>): Draft {
  return { ...draft, lines: draft.lines.map((line) => (line.key === key ? { ...line, ...change } : line)) }
}

export function removeLine(draft: Draft, key: string): Draft {
  const removed = draft.lines.find((line) => line.key === key)
  return {
    ...draft,
    lines: draft.lines.filter((line) => line.key !== key),
    removedLineIds:
      removed?.lineId === null || removed === undefined ? draft.removedLineIds : [...draft.removedLineIds, removed.lineId],
  }
}

// The server's limits (`LineItemCreateRequest`): quantity @Digits(8, 2) above zero, price @Digits(10, 2) zero or more.
const WHOLE_JOBS = /^\d{1,8}$/
const PART_QUANTITY = /^\d{1,8}(\.\d{1,2})?$/
const PRICE = /^\d{1,10}(\.\d{1,2})?$/

export interface LineErrors {
  quantity?: string
  unitPrice?: string
}

/** Client-side convenience checks mirroring the server's quantity and price rules. */
export function lineErrors(line: DraftLine): LineErrors {
  const errors: LineErrors = {}
  const quantity = line.quantity.trim()
  if (line.kind === 'SERVICE') {
    if (!WHOLE_JOBS.test(quantity) || Number(quantity) < 1) {
      errors.quantity = 'Enter a whole number of jobs, 1 or more.'
    }
  } else if (!PART_QUANTITY.test(quantity) || Number(quantity) <= 0) {
    errors.quantity = 'Enter a quantity above 0 with at most 2 decimals.'
  }
  if (!PRICE.test(line.unitPrice.trim())) errors.unitPrice = 'Enter a price of 0 or more with at most 2 decimals.'
  return errors
}

export function isValid(line: DraftLine): boolean {
  const errors = lineErrors(line)
  return errors.quantity === undefined && errors.unitPrice === undefined
}

/** The preview line total with two decimals, or `null` while the line is invalid. */
export function previewLineTotal(line: DraftLine): string | null {
  return isValid(line) ? formatCents(lineTotalCents(line.quantity.trim(), line.unitPrice.trim())) : null
}

/** The preview total of the valid lines; invalid lines are not counted (and block saving). */
export function previewTotal(draft: Draft): string {
  return formatCents(
    draft.lines.filter(isValid).reduce((sum, line) => sum + lineTotalCents(line.quantity.trim(), line.unitPrice.trim()), 0n),
  )
}

function priceChanged(line: DraftLine): boolean {
  return !sameDecimal(line.unitPrice.trim(), line.basePrice)
}

function lineChanged(line: DraftLine): boolean {
  return (
    line.lineId === null ||
    line.savedQuantity === null ||
    !sameDecimal(line.quantity.trim(), line.savedQuantity) ||
    priceChanged(line)
  )
}

export function isDirty(draft: Draft): boolean {
  return draft.removedLineIds.length > 0 || draft.lines.some(lineChanged)
}

export function hasInvalidLines(draft: Draft): boolean {
  return draft.lines.some((line) => !isValid(line))
}

export type LineChange =
  | { type: 'delete'; lineId: number }
  | { type: 'update'; lineId: number; request: LineItemUpdateRequest }
  | { type: 'add'; request: LineItemCreateRequest }

/**
 * The requests that turn the saved lines into the draft: deletes first, then updates, then adds. A price is sent only
 * when it differs from the saved or price-list price, and only by a role that may override it.
 */
export function changesOf(draft: Draft, role: Role): LineChange[] {
  const override = canOverridePrice(role)
  const changes: LineChange[] = draft.removedLineIds.map((lineId) => ({ type: 'delete', lineId }))
  for (const line of draft.lines) {
    if (line.lineId === null || !lineChanged(line)) continue
    const request: LineItemUpdateRequest = { quantity: Number(line.quantity.trim()) }
    if (override && priceChanged(line)) request.unitPrice = Number(line.unitPrice.trim())
    changes.push({ type: 'update', lineId: line.lineId, request })
  }
  for (const line of draft.lines) {
    if (line.lineId !== null) continue
    const request: LineItemCreateRequest =
      line.kind === 'SERVICE'
        ? { serviceId: line.catalogId, quantity: Number(line.quantity.trim()) }
        : { partId: line.catalogId, quantity: Number(line.quantity.trim()) }
    if (override && priceChanged(line)) request.unitPrice = Number(line.unitPrice.trim())
    changes.push({ type: 'add', request })
  }
  return changes
}
