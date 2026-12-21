import { useEffect, useState } from 'react'
import type { Role } from '../../api/types'
import { errorMessage } from '../../layout/usePagedList'
import { listServices, type RepairService } from '../catalog/catalogApi'
import {
  addLine,
  canOverridePrice,
  changeLine,
  changesOf,
  draftFrom,
  hasInvalidLines,
  isDirty,
  lineErrors,
  lineItemsEditableBy,
  moneyText,
  previewLineTotal,
  previewTotal,
  removeLine,
  type Draft,
  type DraftLine,
  type LineChange,
} from './lineItemDraft'
import { STATUS_LABELS } from './statusLabels'
import {
  addLineItem,
  deleteLineItem,
  getWorkOrder,
  listPartOptions,
  PRICE_LIST_OPTIONS_SIZE,
  updateLineItem,
  type PartOption,
  type WorkOrderDetail,
} from './workOrdersApi'
import { TableScroll } from '../../layout/TableScroll'

type PriceList = { services: RepairService[]; parts: PartOption[] } | { error: string }

/** Active services and parts by name; both staff roles may read them (a mechanic gets parts without purchase price). */
function usePriceList(): PriceList | null {
  const [priceList, setPriceList] = useState<PriceList | null>(null)
  useEffect(() => {
    const controller = new AbortController()
    Promise.all([
      listServices({ active: true }, { page: 0, size: PRICE_LIST_OPTIONS_SIZE, sort: 'name' }, controller.signal),
      listPartOptions(controller.signal),
    ]).then(
      ([services, parts]) => {
        setPriceList({ services: services.content, parts: parts.content })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setPriceList({ error: errorMessage(error, 'Loading the price list failed.') })
      },
    )
    return () => {
      controller.abort()
    }
  }, [])
  return priceList
}

function frozenMessage(role: Role, order: WorkOrderDetail): string {
  const status = STATUS_LABELS[order.status]
  if (role === 'MECHANIC') {
    return `Services and parts can be recorded while the work is in progress or on hold; this order is ${status}.`
  }
  return `Services and parts are frozen in status ${status}; only a rollback to In progress makes them editable again.`
}

function apply(orderId: number, change: LineChange): Promise<WorkOrderDetail> {
  switch (change.type) {
    case 'delete':
      return deleteLineItem(orderId, change.lineId)
    case 'update':
      return updateLineItem(orderId, change.lineId, change.request)
    case 'add':
      return addLineItem(orderId, change.request)
  }
}

interface LineItemsEditorProps {
  order: WorkOrderDetail
  role: Role
  /**
   * Called with the server's order after a save. When some requests succeeded before one failed, the order is read again
   * and `problem` says what went wrong; the caller should show the new state (and remount the editor) either way.
   */
  onSaved: (order: WorkOrderDetail, problem: string | null) => void
}

/**
 * The services and parts of an order with a live total. Changes stay local (the total is a preview computed like the
 * server does) until "Save changes" sends them line by line; the server's total then replaces the preview.
 */
export function LineItemsEditor({ order, role, onSaved }: LineItemsEditorProps) {
  const priceList = usePriceList()
  const [draft, setDraft] = useState<Draft>(() => draftFrom(order.lineItems))
  const [saving, setSaving] = useState(false)
  const [problem, setProblem] = useState<string | null>(null)
  const [serviceChoice, setServiceChoice] = useState('')
  const [partChoice, setPartChoice] = useState('')

  const editable = lineItemsEditableBy(role, order.status)
  const override = editable && canOverridePrice(role)
  const dirty = isDirty(draft)
  const services = priceList !== null && 'services' in priceList ? priceList.services : []
  const parts = priceList !== null && 'parts' in priceList ? priceList.parts : []

  function standardHoursOf(line: DraftLine): number | null {
    if (line.kind !== 'SERVICE') return null
    return services.find((service) => service.id === line.catalogId)?.standardHours ?? null
  }

  async function save() {
    const changes = changesOf(draft, role)
    setSaving(true)
    setProblem(null)
    let latest: WorkOrderDetail | null = null
    try {
      for (const change of changes) latest = await apply(order.id, change)
      onSaved(latest ?? order, null)
    } catch (error) {
      const message = errorMessage(error, 'Saving the services and parts failed. Please try again.')
      if (latest === null) {
        // Nothing reached the server: keep the user's draft and let them correct it.
        setProblem(message)
        setSaving(false)
        return
      }
      let reloaded = latest
      try {
        reloaded = await getWorkOrder(order.id)
      } catch {
        // The last successful answer is still a consistent state of the order.
      }
      onSaved(reloaded, `${message} The changes before it were saved; the list shows what the server holds now.`)
    }
  }

  return (
    <section aria-labelledby="line-items-title" className="line-items">
      <h2 id="line-items-title">Services and parts</h2>
      {!editable && <p className="notice">{frozenMessage(role, order)}</p>}
      {problem !== null && (
        <p role="alert" className="form-error">
          {problem}
        </p>
      )}

      {draft.lines.length === 0 ? (
        <p>No services or parts yet.</p>
      ) : (
        <TableScroll>
          <table className="data-table" aria-label="Line items">
            <thead>
              <tr>
                <th scope="col">Type</th>
                <th scope="col">Code</th>
                <th scope="col">Name</th>
                <th scope="col" className="numeric">
                  Quantity
                </th>
                <th scope="col" className="numeric">
                  Unit price
                </th>
                <th scope="col" className="numeric">
                  Line total
                </th>
                {editable && (
                  <th scope="col">
                    <span className="visually-hidden">Actions</span>
                  </th>
                )}
              </tr>
            </thead>
            <tbody>
              {draft.lines.map((line) => (
                <LineRow
                  key={line.key}
                  line={line}
                  editable={editable}
                  override={override}
                  standardHours={standardHoursOf(line)}
                  onChange={(change) => {
                    setDraft((previous) => changeLine(previous, line.key, change))
                  }}
                  onRemove={() => {
                    setDraft((previous) => removeLine(previous, line.key))
                  }}
                />
              ))}
            </tbody>
          </table>
        </TableScroll>
      )}

      <div className="order-totals">
        {dirty ? (
          <>
            <p>
              Total preview: <output aria-label="Total preview">{previewTotal(draft)}</output> (not saved yet)
            </p>
            <p>
              Saved total: <output aria-label="Saved total">{moneyText(order.total)}</output>
            </p>
          </>
        ) : (
          <p>
            Total: <output aria-label="Total">{moneyText(order.total)}</output>
          </p>
        )}
      </div>

      {editable && (
        <>
          {priceList === null && <p role="status">Loading the price list...</p>}
          {priceList !== null && 'error' in priceList && (
            <p role="alert" className="form-error">
              {priceList.error}
            </p>
          )}
          <div className="line-pickers">
            <div className="form-field">
              <label htmlFor="add-service">Service</label>
              <select
                id="add-service"
                value={serviceChoice}
                onChange={(event) => {
                  setServiceChoice(event.target.value)
                }}
              >
                <option value="">Choose a service</option>
                {services.map((service) => (
                  <option key={service.id} value={String(service.id)}>
                    {service.code} {service.name}: {moneyText(service.price)} per job
                  </option>
                ))}
              </select>
              <button
                type="button"
                disabled={serviceChoice === ''}
                onClick={() => {
                  const service = services.find((candidate) => String(candidate.id) === serviceChoice)
                  if (service === undefined) return
                  setDraft((previous) =>
                    addLine(previous, {
                      kind: 'SERVICE',
                      catalogId: service.id,
                      code: service.code,
                      name: service.name,
                      price: service.price,
                    }),
                  )
                  setServiceChoice('')
                }}
              >
                Add service
              </button>
            </div>
            <div className="form-field">
              <label htmlFor="add-part">Part</label>
              <select
                id="add-part"
                value={partChoice}
                onChange={(event) => {
                  setPartChoice(event.target.value)
                }}
              >
                <option value="">Choose a part</option>
                {parts.map((part) => (
                  <option key={part.id} value={String(part.id)}>
                    {part.sku} {part.name}: {moneyText(part.salePrice)}
                  </option>
                ))}
              </select>
              <button
                type="button"
                disabled={partChoice === ''}
                onClick={() => {
                  const part = parts.find((candidate) => String(candidate.id) === partChoice)
                  if (part === undefined) return
                  setDraft((previous) =>
                    addLine(previous, {
                      kind: 'PART',
                      catalogId: part.id,
                      code: part.sku,
                      name: part.name,
                      price: part.salePrice,
                    }),
                  )
                  setPartChoice('')
                }}
              >
                Add part
              </button>
            </div>
          </div>
          <div className="form-actions">
            <button
              type="button"
              disabled={!dirty || saving || hasInvalidLines(draft)}
              onClick={() => {
                void save()
              }}
            >
              {saving ? 'Saving...' : 'Save changes'}
            </button>
            <button
              type="button"
              disabled={!dirty || saving}
              onClick={() => {
                setDraft(draftFrom(order.lineItems))
                setProblem(null)
              }}
            >
              Discard changes
            </button>
          </div>
        </>
      )}
    </section>
  )
}

interface LineRowProps {
  line: DraftLine
  editable: boolean
  override: boolean
  standardHours: number | null
  onChange: (change: { quantity?: string; unitPrice?: string }) => void
  onRemove: () => void
}

function LineRow({ line, editable, override, standardHours, onChange, onRemove }: LineRowProps) {
  const errors = editable ? lineErrors(line) : {}
  const quantityId = `${line.key}-quantity`
  const priceId = `${line.key}-price`
  const lineTotal = previewLineTotal(line)
  const quantityHint = line.kind === 'SERVICE' ? 'jobs' : null
  return (
    <tr>
      <td>{line.kind === 'SERVICE' ? 'Service' : 'Part'}</td>
      <td>{line.code}</td>
      <td>
        {line.name}
        {standardHours !== null && (
          <span className="field-hint"> Standard hours: {standardHours} (information only, not billed per hour)</span>
        )}
      </td>
      <td className="numeric">
        {editable ? (
          <>
            <input
              id={quantityId}
              aria-label={`Quantity of ${line.name}`}
              inputMode={line.kind === 'SERVICE' ? 'numeric' : 'decimal'}
              size={8}
              value={line.quantity}
              aria-invalid={errors.quantity !== undefined}
              aria-describedby={errors.quantity === undefined ? undefined : `${quantityId}-error`}
              onChange={(event) => {
                onChange({ quantity: event.target.value })
              }}
            />
            {quantityHint !== null && <span className="field-hint"> {quantityHint}</span>}
            {errors.quantity !== undefined && (
              <p id={`${quantityId}-error`} className="field-error">
                {errors.quantity}
              </p>
            )}
          </>
        ) : (
          line.quantity
        )}
      </td>
      <td className="numeric">
        {override ? (
          <>
            <input
              id={priceId}
              aria-label={`Unit price of ${line.name}`}
              inputMode="decimal"
              size={10}
              value={line.unitPrice}
              aria-invalid={errors.unitPrice !== undefined}
              aria-describedby={errors.unitPrice === undefined ? undefined : `${priceId}-error`}
              onChange={(event) => {
                onChange({ unitPrice: event.target.value })
              }}
            />
            {errors.unitPrice !== undefined && (
              <p id={`${priceId}-error`} className="field-error">
                {errors.unitPrice}
              </p>
            )}
          </>
        ) : (
          line.unitPrice
        )}
      </td>
      <td className="numeric">{lineTotal ?? '-'}</td>
      {editable && (
        <td>
          <button type="button" className="button-danger" aria-label={`Remove ${line.name}`} onClick={onRemove}>
            Remove
          </button>
        </td>
      )}
    </tr>
  )
}
