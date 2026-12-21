import { useEffect, useState, type SubmitEvent } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router'
import { ApiError } from '../../api/errors'
import type { WorkOrderStatus } from '../../api/types'
import { useAuth } from '../../auth/useAuth'
import { LoadedEntity } from '../../layout/LoadedEntity'
import { useEntity } from '../../layout/useEntity'
import { errorMessage } from '../../layout/usePagedList'
import { noticeFrom, parseId } from '../catalog/catalogSupport'
import { StatusBadge } from '../customers/VisitTimeline'
import { findOwners, listVehicles, type OwnerCandidate, type Vehicle } from '../vehicles/vehiclesApi'
import { LineItemsEditor } from './LineItemsEditor'
import { moneyText } from './lineItemDraft'
import { PaymentsPanel } from './PaymentsPanel'
import { STATUS_LABELS } from './statusLabels'
import { TransitionPanel } from './TransitionPanel'
import {
  createWorkOrder,
  getWorkOrder,
  listActiveMechanics,
  updateWorkOrder,
  type MechanicOption,
  type OrderEmployee,
  type WorkOrderDetail,
} from './workOrdersApi'

/** `WorkOrderCreateRequest`/`WorkOrderUpdateRequest`: `@Size(max = 2000)`. */
const COMPLAINT_MAX = 2000

/** Statuses in which an ADMIN may change complaint and mechanic (`WorkOrderStateMachine.isDetailEditable`). */
const DETAIL_EDITABLE: readonly WorkOrderStatus[] = ['APPOINTMENT', 'WORK_ORDER', 'IN_PROGRESS', 'ON_HOLD']

type Options<T> = { items: T[] } | { error: string }

/** Active mechanics only: an order can be assigned to nobody else. The client filter repeats the server's. */
function useActiveMechanics(): Options<MechanicOption> | null {
  const [result, setResult] = useState<Options<MechanicOption> | null>(null)
  useEffect(() => {
    const controller = new AbortController()
    listActiveMechanics(controller.signal).then(
      (page) => {
        setResult({ items: page.content.filter((mechanic) => mechanic.active) })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({ error: errorMessage(error, 'Loading the mechanics failed.') })
      },
    )
    return () => {
      controller.abort()
    }
  }, [])
  return result
}

interface MechanicSelectProps {
  value: string
  onChange: (value: string) => void
  /** The mechanic assigned now; kept as a choice even when no longer active, so saving the complaint does not unassign. */
  current?: OrderEmployee | null
  error?: string
}

function MechanicSelect({ value, onChange, current = null, error }: MechanicSelectProps) {
  const mechanics = useActiveMechanics()
  const items = mechanics !== null && 'items' in mechanics ? mechanics.items : []
  const currentMissing = current !== null && !items.some((mechanic) => mechanic.id === current.id)
  const describedBy = [mechanics !== null && 'error' in mechanics ? 'order-mechanic-load-error' : null, error === undefined ? null : 'order-mechanic-error']
    .filter((part) => part !== null)
    .join(' ')
  return (
    <div className="form-field">
      <label htmlFor="order-mechanic">Mechanic</label>
      <select
        id="order-mechanic"
        value={value}
        aria-invalid={error !== undefined}
        aria-describedby={describedBy === '' ? undefined : describedBy}
        onChange={(event) => {
          onChange(event.target.value)
        }}
      >
        <option value="">Unassigned</option>
        {currentMissing && mechanics !== null && (
          <option value={String(current.id)}>{current.fullName} (assigned, no longer active)</option>
        )}
        {items.map((mechanic) => (
          <option key={mechanic.id} value={String(mechanic.id)}>
            {mechanic.fullName}
          </option>
        ))}
      </select>
      {mechanics === null && <span className="field-hint">Loading mechanics...</span>}
      {mechanics !== null && 'error' in mechanics && (
        <p id="order-mechanic-load-error" className="field-error">
          {mechanics.error}
        </p>
      )}
      {error !== undefined && (
        <p id="order-mechanic-error" className="field-error">
          {error}
        </p>
      )}
    </div>
  )
}

interface ComplaintFieldProps {
  value: string
  onChange: (value: string) => void
  error?: string
  hint: string
}

function ComplaintField({ value, onChange, error, hint }: ComplaintFieldProps) {
  const describedBy = ['order-complaint-hint', error === undefined ? null : 'order-complaint-error']
    .filter((part) => part !== null)
    .join(' ')
  return (
    <div className="form-field">
      <label htmlFor="order-complaint">Complaint</label>
      <textarea
        id="order-complaint"
        rows={3}
        maxLength={COMPLAINT_MAX}
        value={value}
        aria-invalid={error !== undefined}
        aria-describedby={describedBy}
        onChange={(event) => {
          onChange(event.target.value)
        }}
      />
      <span id="order-complaint-hint" className="field-hint">
        {hint}
      </span>
      {error !== undefined && (
        <p id="order-complaint-error" className="field-error">
          {error}
        </p>
      )}
    </div>
  )
}

type SearchState =
  | { kind: 'idle' }
  | { kind: 'searching' }
  | { kind: 'found'; candidates: OwnerCandidate[]; total: number }
  | { kind: 'error'; message: string }

interface CustomerPickerProps {
  customer: OwnerCandidate | null
  error?: string
  onChange: (customer: OwnerCandidate) => void
}

/** Finds the customer among live customers (the search never returns soft-deleted ones). */
function CustomerPicker({ customer, error, onChange }: CustomerPickerProps) {
  const [text, setText] = useState('')
  const [search, setSearch] = useState<SearchState>({ kind: 'idle' })

  async function runSearch() {
    const query = text.trim()
    if (query.length < 2) {
      setSearch({ kind: 'error', message: 'Enter at least 2 characters of a name or phone number.' })
      return
    }
    setSearch({ kind: 'searching' })
    try {
      const page = await findOwners(query)
      setSearch({ kind: 'found', candidates: page.content, total: page.totalElements })
    } catch (failure) {
      setSearch({ kind: 'error', message: errorMessage(failure, 'Searching failed. Please try again.') })
    }
  }

  return (
    <fieldset className="owner-selector" aria-describedby={error === undefined ? undefined : 'order-customer-error'}>
      <legend>Customer</legend>
      <p>{customer === null ? 'No customer chosen yet.' : `Customer: ${customer.fullName}, ${customer.phone}`}</p>
      {error !== undefined && (
        <p id="order-customer-error" className="field-error">
          {error}
        </p>
      )}
      <div className="owner-search">
        <label htmlFor="order-customer-search">Find customer</label>
        <input
          id="order-customer-search"
          type="search"
          value={text}
          maxLength={100}
          onChange={(event) => {
            setText(event.target.value)
          }}
          onKeyDown={(event) => {
            // Enter searches instead of submitting the whole order form.
            if (event.key === 'Enter') {
              event.preventDefault()
              void runSearch()
            }
          }}
        />
        <button
          type="button"
          disabled={search.kind === 'searching'}
          onClick={() => {
            void runSearch()
          }}
        >
          Search
        </button>
      </div>
      {search.kind === 'searching' && <p role="status">Searching...</p>}
      {search.kind === 'error' && (
        <p role="alert" className="form-error">
          {search.message}
        </p>
      )}
      {search.kind === 'found' && search.candidates.length === 0 && <p>No customers found.</p>}
      {search.kind === 'found' && search.candidates.length > 0 && (
        <>
          <ul className="owner-candidates" aria-label="Matching customers">
            {search.candidates.map((candidate) => (
              <li key={candidate.id}>
                <span>
                  {candidate.fullName}, {candidate.phone}
                </span>{' '}
                <button
                  type="button"
                  aria-label={`Choose ${candidate.fullName}`}
                  onClick={() => {
                    onChange(candidate)
                    setSearch({ kind: 'idle' })
                    setText('')
                  }}
                >
                  Choose
                </button>
              </li>
            ))}
          </ul>
          {search.total > search.candidates.length && (
            <p>
              Showing {search.candidates.length} of {search.total} customers; type more to narrow the search.
            </p>
          )}
        </>
      )}
    </fieldset>
  )
}

/** The server's page cap; a customer with more vehicles than this is not expected. */
const VEHICLES_SIZE = 100

type VehicleOptions = { customerId: number; result: Options<Vehicle> }

/** The live vehicles the customer owns now; deleted ones are left out (the list already excludes them). */
function useCustomerVehicles(customerId: number | null): Options<Vehicle> | null {
  const [state, setState] = useState<VehicleOptions | null>(null)
  useEffect(() => {
    if (customerId === null) return
    const controller = new AbortController()
    listVehicles({ customerId }, { page: 0, size: VEHICLES_SIZE, sort: 'id' }, controller.signal).then(
      (page) => {
        setState({ customerId, result: { items: page.content.filter((vehicle) => !vehicle.deleted) } })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setState({ customerId, result: { error: errorMessage(error, 'Loading the vehicles failed.') } })
      },
    )
    return () => {
      controller.abort()
    }
  }, [customerId])
  return state !== null && state.customerId === customerId ? state.result : null
}

function vehicleLabel(vehicle: { make: string; model: string; modelYear: number | null; licensePlate: string }): string {
  const year = vehicle.modelYear === null ? '' : ` (${String(vehicle.modelYear)})`
  return `${vehicle.make} ${vehicle.model}${year}, ${vehicle.licensePlate}`
}

interface NewOrderErrors {
  customerId?: string
  vehicleId?: string
  complaint?: string
  mechanicId?: string
}

/** `/work-orders/new` (ADMIN): an Appointment for a customer's vehicle; services and parts are added on the order page. */
export function NewWorkOrderPage() {
  const navigate = useNavigate()
  const [customer, setCustomer] = useState<OwnerCandidate | null>(null)
  const [vehicleId, setVehicleId] = useState('')
  const [complaint, setComplaint] = useState('')
  const [mechanicId, setMechanicId] = useState('')
  const [errors, setErrors] = useState<NewOrderErrors>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const vehicles = useCustomerVehicles(customer?.id ?? null)

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const found: NewOrderErrors = {}
    if (customer === null) found.customerId = 'Choose the customer.'
    if (vehicleId === '') found.vehicleId = 'Choose the vehicle.'
    setErrors(found)
    setFormError(null)
    if (customer === null || vehicleId === '') return

    setSubmitting(true)
    try {
      const created = await createWorkOrder({
        customerId: customer.id,
        vehicleId: Number(vehicleId),
        complaint: complaint.trim() === '' ? null : complaint.trim(),
        mechanicId: mechanicId === '' ? null : Number(mechanicId),
      })
      void navigate(`/work-orders/${String(created.id)}`, {
        state: { notice: `Work order #${String(created.id)} was created. Add services and parts below.` },
      })
    } catch (error) {
      if (error instanceof ApiError) {
        setErrors({
          customerId: error.fieldError('customerId'),
          vehicleId: error.fieldError('vehicleId'),
          complaint: error.fieldError('complaint'),
          mechanicId: error.fieldError('mechanicId'),
        })
      }
      setFormError(errorMessage(error, 'Creating the work order failed. Please try again.'))
      setSubmitting(false)
    }
  }

  const vehicleItems = vehicles !== null && 'items' in vehicles ? vehicles.items : []
  const vehicleDescribedBy = errors.vehicleId === undefined ? undefined : 'order-vehicle-error'

  return (
    <section aria-labelledby="new-order-title" className="page">
      <h1 id="new-order-title">New work order</h1>
      <form
        className="entity-form"
        noValidate
        onSubmit={(event) => {
          void submit(event)
        }}
      >
        {formError !== null && (
          <p role="alert" className="form-error">
            {formError}
          </p>
        )}
        <CustomerPicker
          customer={customer}
          error={errors.customerId}
          onChange={(chosen) => {
            setCustomer(chosen)
            setVehicleId('')
          }}
        />
        <div className="form-field">
          <label htmlFor="order-vehicle">Vehicle</label>
          <select
            id="order-vehicle"
            value={vehicleId}
            disabled={customer === null}
            aria-invalid={errors.vehicleId !== undefined}
            aria-describedby={vehicleDescribedBy}
            onChange={(event) => {
              setVehicleId(event.target.value)
            }}
          >
            <option value="">{customer === null ? 'Choose the customer first' : 'Choose a vehicle'}</option>
            {vehicleItems.map((vehicle) => (
              <option key={vehicle.id} value={String(vehicle.id)}>
                {vehicleLabel(vehicle)}
              </option>
            ))}
          </select>
          {customer !== null && vehicles === null && <span className="field-hint">Loading vehicles...</span>}
          {vehicles !== null && 'error' in vehicles && <p className="field-error">{vehicles.error}</p>}
          {customer !== null && vehicles !== null && 'items' in vehicles && vehicles.items.length === 0 && (
            <p>
              {customer.fullName} has no vehicles.{' '}
              <Link to={`/vehicles/new?customerId=${String(customer.id)}`}>Add a vehicle</Link>
            </p>
          )}
          {errors.vehicleId !== undefined && (
            <p id="order-vehicle-error" className="field-error">
              {errors.vehicleId}
            </p>
          )}
        </div>
        <ComplaintField
          value={complaint}
          onChange={setComplaint}
          error={errors.complaint}
          hint="Optional for an appointment; required before the work order is opened."
        />
        <MechanicSelect value={mechanicId} onChange={setMechanicId} error={errors.mechanicId} />
        <div className="form-actions">
          <button type="submit" disabled={submitting}>
            {submitting ? 'Creating...' : 'Create work order'}
          </button>
          <Link to="/work-orders">Cancel</Link>
        </div>
      </form>
    </section>
  )
}

interface OrderDetailsFormProps {
  order: WorkOrderDetail
  onSaved: (order: WorkOrderDetail) => void
}

/** Complaint and mechanic of an order (ADMIN, before Ready). An opened order must keep both, as the server requires. */
function OrderDetailsForm({ order, onSaved }: OrderDetailsFormProps) {
  const [complaint, setComplaint] = useState(order.complaint ?? '')
  const [mechanicId, setMechanicId] = useState(order.mechanic === null ? '' : String(order.mechanic.id))
  const [errors, setErrors] = useState<{ complaint?: string; mechanicId?: string }>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const found: { complaint?: string; mechanicId?: string } = {}
    if (order.status !== 'APPOINTMENT') {
      if (complaint.trim() === '') found.complaint = 'An opened work order needs a complaint.'
      if (mechanicId === '') found.mechanicId = 'An opened work order needs a mechanic.'
    }
    setErrors(found)
    setFormError(null)
    if (found.complaint !== undefined || found.mechanicId !== undefined) return

    setSubmitting(true)
    try {
      const saved = await updateWorkOrder(order.id, {
        complaint: complaint.trim() === '' ? null : complaint.trim(),
        mechanicId: mechanicId === '' ? null : Number(mechanicId),
      })
      onSaved(saved)
    } catch (error) {
      if (error instanceof ApiError) {
        setErrors({ complaint: error.fieldError('complaint'), mechanicId: error.fieldError('mechanicId') })
      }
      setFormError(errorMessage(error, 'Saving the work order failed. Please try again.'))
      setSubmitting(false)
    }
  }

  return (
    <form
      className="entity-form"
      aria-label="Order details"
      noValidate
      onSubmit={(event) => {
        void submit(event)
      }}
    >
      {formError !== null && (
        <p role="alert" className="form-error">
          {formError}
        </p>
      )}
      <ComplaintField
        value={complaint}
        onChange={setComplaint}
        error={errors.complaint}
        hint="Required once the work order is opened."
      />
      <MechanicSelect value={mechanicId} onChange={setMechanicId} current={order.mechanic} error={errors.mechanicId} />
      <div className="form-actions">
        <button type="submit" disabled={submitting}>
          {submitting ? 'Saving...' : 'Save details'}
        </button>
      </div>
    </form>
  )
}

interface Saved {
  order: WorkOrderDetail
  /** Changes whenever the line items were saved, so the editor starts again from the server's lines. */
  linesVersion: number
  /** Changes whenever the details were saved, so their form starts again from the server's values. */
  detailsVersion: number
  message: { kind: 'notice' | 'problem'; text: string } | null
}

/**
 * `/work-orders/:id` (ADMIN): the order with its status actions, details form, services and parts with a live total,
 * and its payments.
 */
export function WorkOrderPage() {
  const { user } = useAuth()
  const id = parseId(useParams().id)
  const navigationNotice = noticeFrom(useLocation().state)
  const loaded = useEntity(id, getWorkOrder, 'Loading the work order failed.')
  const [saved, setSaved] = useState<Saved | null>(null)

  if (user === null) return null
  const current = saved !== null && saved.order.id === id ? saved : null
  const state = current === null ? loaded : { status: 'loaded' as const, value: current.order }
  const message = current?.message ?? (navigationNotice === null ? null : { kind: 'notice' as const, text: navigationNotice })

  return (
    <section aria-labelledby="order-title" className="page">
      <h1 id="order-title">{id === null ? 'Work order' : `Work order #${String(id)}`}</h1>
      <LoadedEntity id={id} state={state} what="work order" back={{ to: '/work-orders', label: 'Back to work orders' }}>
        {(order) => (
          <>
            {message !== null &&
              (message.kind === 'notice' ? (
                <p className="notice">{message.text}</p>
              ) : (
                <p role="alert" className="form-error">
                  {message.text}
                </p>
              ))}
            <dl className="details">
              <dt>Status</dt>
              <dd>
                <StatusBadge status={order.status} />
              </dd>
              <dt>Customer</dt>
              <dd>
                <Link to={`/customers/${String(order.customer.id)}`}>{order.customer.fullName}</Link>
                {order.customer.deleted && ' (deleted)'}
              </dd>
              <dt>Vehicle</dt>
              <dd>
                <Link to={`/vehicles/${String(order.vehicle.id)}`}>{vehicleLabel(order.vehicle)}</Link>
                {order.vehicle.deleted && ' (deleted)'}
              </dd>
              <dt>Intake</dt>
              <dd>
                <time dateTime={order.intakeDate}>{new Date(order.intakeDate).toLocaleString()}</time>
              </dd>
              <dt>Advisor</dt>
              <dd>{order.advisor?.fullName ?? 'None'}</dd>
              <dt>Outstanding balance</dt>
              <dd>{moneyText(order.outstandingBalance)}</dd>
            </dl>
            <TransitionPanel
              order={order}
              onTransitioned={(next) => {
                // A new status changes what may be edited, so the details form and the line editor start again.
                setSaved({
                  order: next,
                  linesVersion: (current?.linesVersion ?? 0) + 1,
                  detailsVersion: (current?.detailsVersion ?? 0) + 1,
                  message: { kind: 'notice', text: `The status is now ${STATUS_LABELS[next.status]}.` },
                })
              }}
            />
            {DETAIL_EDITABLE.includes(order.status) ? (
              <OrderDetailsForm
                key={`details-${String(current?.detailsVersion ?? 0)}`}
                order={order}
                onSaved={(next) => {
                  setSaved({
                    order: next,
                    linesVersion: current?.linesVersion ?? 0,
                    detailsVersion: (current?.detailsVersion ?? 0) + 1,
                    message: { kind: 'notice', text: 'The details were saved.' },
                  })
                }}
              />
            ) : (
              <dl className="details">
                <dt>Complaint</dt>
                <dd>{order.complaint ?? 'None'}</dd>
                <dt>Mechanic</dt>
                <dd>{order.mechanic?.fullName ?? 'Unassigned'}</dd>
              </dl>
            )}
            <LineItemsEditor
              key={`lines-${String(current?.linesVersion ?? 0)}`}
              order={order}
              role={user.role}
              onSaved={(next, problem) => {
                setSaved({
                  order: next,
                  linesVersion: (current?.linesVersion ?? 0) + 1,
                  detailsVersion: current?.detailsVersion ?? 0,
                  message:
                    problem === null
                      ? { kind: 'notice', text: `Saved. The total is ${moneyText(next.total)}.` }
                      : { kind: 'problem', text: problem },
                })
              }}
            />
            <PaymentsPanel
              order={order}
              onChanged={(next) => {
                setSaved({
                  order: next,
                  linesVersion: current?.linesVersion ?? 0,
                  detailsVersion: current?.detailsVersion ?? 0,
                  message: null,
                })
              }}
            />
            <p className="row-actions">
              <Link to={`/audit-log?entityType=WORK_ORDER&entityId=${String(order.id)}`}>Audit log of this order</Link>
              <Link to="/work-orders">Back to work orders</Link>
            </p>
          </>
        )}
      </LoadedEntity>
    </section>
  )
}
