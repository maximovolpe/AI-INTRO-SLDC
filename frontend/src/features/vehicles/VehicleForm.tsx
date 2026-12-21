import { useEffect, useState, type SubmitEvent } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import { ApiError } from '../../api/errors'
import { getCustomer } from '../customers/customersApi'
import { loadOwner, parseId, type Owner } from './vehicleSupport'
import {
  createVehicle,
  findOwners,
  getVehicle,
  updateVehicle,
  VEHICLE_LIMITS,
  type OwnerCandidate,
  type Vehicle,
  type VehicleRequest,
} from './vehiclesApi'

type TextField = 'make' | 'model' | 'modelYear' | 'vin' | 'licensePlate' | 'mileage' | 'color'

type FormValues = Record<TextField, string>

type FieldName = TextField | 'customerId'

type FieldErrors = Partial<Record<FieldName, string | undefined>>

const TEXT_FIELDS: readonly TextField[] = ['make', 'model', 'modelYear', 'vin', 'licensePlate', 'mileage', 'color']

const ALL_FIELDS: readonly FieldName[] = ['customerId', ...TEXT_FIELDS]

const EMPTY: FormValues = { make: '', model: '', modelYear: '', vin: '', licensePlate: '', mileage: '', color: '' }

const LABELS: Record<TextField, string> = {
  make: 'Make',
  model: 'Model',
  modelYear: 'Model year (optional)',
  vin: 'VIN',
  licensePlate: 'License plate',
  mileage: 'Mileage (km)',
  color: 'Colour (optional)',
}

const INPUT_PROPS: Record<TextField, { inputMode?: 'numeric'; maxLength?: number; autoCapitalize?: string }> = {
  make: { maxLength: VEHICLE_LIMITS.make },
  model: { maxLength: VEHICLE_LIMITS.model },
  modelYear: { inputMode: 'numeric', maxLength: 4 },
  vin: { maxLength: VEHICLE_LIMITS.vin, autoCapitalize: 'characters' },
  licensePlate: { maxLength: VEHICLE_LIMITS.licensePlate, autoCapitalize: 'characters' },
  mileage: { inputMode: 'numeric' },
  color: { maxLength: VEHICLE_LIMITS.color },
}

// Mirrors the server's `@Vin`: 17 characters, letters and digits without I, O and Q, after trimming and upper-casing.
const VIN_PATTERN = /^[A-HJ-NPR-Z0-9]{17}$/
const DIGITS = /^\d+$/

/** The server allows 1900 to next year (by its clock); the client uses the browser's clock for the same check. */
function lastModelYear(): number {
  return new Date().getFullYear() + 1
}

function tooLong(value: string, limit: number): string | undefined {
  return value.length > limit ? `Use at most ${String(limit)} characters.` : undefined
}

function validate(values: FormValues, owner: Owner | null): FieldErrors {
  const errors: FieldErrors = {}
  if (owner === null) errors.customerId = 'Choose the owner.'

  const make = values.make.trim()
  errors.make = make === '' ? 'Enter the make.' : tooLong(make, VEHICLE_LIMITS.make)
  const model = values.model.trim()
  errors.model = model === '' ? 'Enter the model.' : tooLong(model, VEHICLE_LIMITS.model)

  const year = values.modelYear.trim()
  if (year !== '') {
    const last = lastModelYear()
    const number = Number(year)
    if (!DIGITS.test(year) || number < VEHICLE_LIMITS.firstModelYear || number > last) {
      errors.modelYear = `Enter a year from ${String(VEHICLE_LIMITS.firstModelYear)} to ${String(last)}, or leave it empty.`
    }
  }

  const vin = values.vin.trim().toUpperCase()
  if (vin === '') errors.vin = 'Enter the VIN.'
  else if (!VIN_PATTERN.test(vin)) errors.vin = 'A VIN has 17 letters and digits, without I, O and Q.'

  const plate = values.licensePlate.trim()
  errors.licensePlate = plate === '' ? 'Enter the license plate.' : tooLong(plate, VEHICLE_LIMITS.licensePlate)

  const mileage = values.mileage.trim()
  if (mileage === '') errors.mileage = 'Enter the mileage.'
  else if (!DIGITS.test(mileage)) errors.mileage = 'Enter the mileage in whole kilometres, 0 or more.'
  else if (Number(mileage) > VEHICLE_LIMITS.maxMileage) errors.mileage = 'This mileage is too large.'

  errors.color = tooLong(values.color.trim(), VEHICLE_LIMITS.color)
  return errors
}

function hasErrors(errors: FieldErrors): boolean {
  return ALL_FIELDS.some((field) => errors[field] !== undefined)
}

function toRequest(values: FormValues, owner: Owner): VehicleRequest {
  const year = values.modelYear.trim()
  const color = values.color.trim()
  return {
    customerId: owner.id,
    make: values.make.trim(),
    model: values.model.trim(),
    modelYear: year === '' ? null : Number(year),
    vin: values.vin.trim().toUpperCase(),
    licensePlate: values.licensePlate.trim(),
    mileage: Number(values.mileage.trim()),
    color: color === '' ? null : color,
  }
}

function toValues(vehicle: Vehicle): FormValues {
  return {
    make: vehicle.make,
    model: vehicle.model,
    modelYear: vehicle.modelYear === null ? '' : String(vehicle.modelYear),
    vin: vehicle.vin,
    licensePlate: vehicle.licensePlate,
    mileage: String(vehicle.mileage),
    color: vehicle.color ?? '',
  }
}

type SearchState =
  | { kind: 'idle' }
  | { kind: 'searching' }
  | { kind: 'found'; candidates: OwnerCandidate[]; total: number }
  | { kind: 'error'; message: string }

interface OwnerSelectorProps {
  owner: Owner | null
  /** The owner when the form opened; choosing someone else is the ownership transfer. */
  originalOwner: Owner | null
  error: string | undefined
  onChange: (owner: Owner) => void
}

/** Chooses the owner among live customers through the search endpoint (name fragment or phone prefix). */
function OwnerSelector({ owner, originalOwner, error, onChange }: OwnerSelectorProps) {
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
      setSearch({
        kind: 'error',
        message: failure instanceof ApiError ? failure.message : 'Searching failed. Please try again.',
      })
    }
  }

  const transfer = originalOwner !== null && owner !== null && owner.id !== originalOwner.id

  return (
    <fieldset
      className="owner-selector"
      aria-invalid={error !== undefined}
      aria-describedby={error !== undefined ? 'vehicle-customerId-error' : undefined}
    >
      <legend>Owner</legend>
      <p id="vehicle-owner">{owner === null ? 'No owner chosen yet.' : `Owner: ${owner.fullName}`}</p>
      {transfer && (
        <p className="notice">
          Saving moves this vehicle from {originalOwner.fullName} to {owner.fullName}. Its existing work orders stay
          with {originalOwner.fullName}.
        </p>
      )}
      <div className="owner-search">
        <label htmlFor="vehicle-owner-search">Find customer</label>
        <input
          id="vehicle-owner-search"
          type="search"
          value={text}
          maxLength={100}
          onChange={(event) => {
            setText(event.target.value)
          }}
          onKeyDown={(event) => {
            // Enter searches instead of submitting the whole vehicle form.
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
                    onChange({ id: candidate.id, fullName: candidate.fullName })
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
      {error !== undefined && (
        <p id="vehicle-customerId-error" className="field-error">
          {error}
        </p>
      )}
    </fieldset>
  )
}

interface VehicleFormProps {
  initialValues?: FormValues
  initialOwner: Owner | null
  submitLabel: string
  cancelTo: string
  /** Saves the request; a rejected `ApiError` is shown on the form (banner plus per-field server errors). */
  onSubmit: (request: VehicleRequest, owner: Owner) => Promise<void>
}

/** Create and edit form of a vehicle, including the owner; validates for convenience and shows the server's verdict. */
export function VehicleForm({ initialValues = EMPTY, initialOwner, submitLabel, cancelTo, onSubmit }: VehicleFormProps) {
  const [values, setValues] = useState<FormValues>(initialValues)
  const [owner, setOwner] = useState<Owner | null>(initialOwner)
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const errors = validate(values, owner)
    setFieldErrors(errors)
    setFormError(null)
    if (hasErrors(errors) || owner === null) return

    setSubmitting(true)
    try {
      await onSubmit(toRequest(values, owner), owner)
    } catch (error) {
      if (error instanceof ApiError) {
        setFieldErrors(Object.fromEntries(ALL_FIELDS.map((field) => [field, error.fieldError(field)])))
        setFormError(error.message)
      } else {
        setFormError('Saving failed unexpectedly. Please try again.')
      }
      setSubmitting(false)
    }
  }

  return (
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
      <OwnerSelector
        owner={owner}
        originalOwner={initialOwner}
        error={fieldErrors.customerId}
        onChange={(chosen) => {
          setOwner(chosen)
          setFieldErrors((previous) => ({ ...previous, customerId: undefined }))
        }}
      />
      {TEXT_FIELDS.map((field) => {
        const id = `vehicle-${field}`
        const error = fieldErrors[field]
        return (
          <div key={field} className="form-field">
            <label htmlFor={id}>{LABELS[field]}</label>
            <input
              id={id}
              name={field}
              type="text"
              {...INPUT_PROPS[field]}
              value={values[field]}
              aria-invalid={error !== undefined}
              aria-describedby={error !== undefined ? `${id}-error` : undefined}
              onChange={(event) => {
                const value = event.target.value
                setValues((previous) => ({ ...previous, [field]: value }))
              }}
            />
            {error !== undefined && (
              <p id={`${id}-error`} className="field-error">
                {error}
              </p>
            )}
          </div>
        )
      })}
      <div className="form-actions">
        <button type="submit" disabled={submitting}>
          {submitting ? 'Saving...' : submitLabel}
        </button>
        <Link to={cancelTo}>Cancel</Link>
      </div>
    </form>
  )
}

function vehicleName(vehicle: Vehicle): string {
  return `${vehicle.make} ${vehicle.model}`
}

type OwnerResult = { key: string; owner: Owner | null }

/**
 * `/vehicles/new`, optionally `?customerId=<id>` (from the customer card): the owner is preset to that live customer.
 * After the create the vehicle card opens.
 */
export function NewVehiclePage() {
  const navigate = useNavigate()
  const [searchParams] = useSearchParams()
  const customerId = parseId(searchParams.get('customerId'))
  const key = String(customerId)
  const [result, setResult] = useState<OwnerResult | null>(null)

  useEffect(() => {
    if (customerId === null) return
    const controller = new AbortController()
    getCustomer(customerId, controller.signal).then(
      (customer) => {
        // A deleted customer cannot get a vehicle; the form then asks for another owner.
        setResult({ key, owner: customer.deleted ? null : { id: customer.id, fullName: customer.fullName } })
      },
      () => {
        if (controller.signal.aborted) return
        setResult({ key, owner: null })
      },
    )
    return () => {
      controller.abort()
    }
  }, [customerId, key])

  async function create(request: VehicleRequest) {
    const created = await createVehicle(request)
    void navigate(`/vehicles/${String(created.id)}`, {
      state: { notice: `Vehicle ${vehicleName(created)} was created.` },
    })
  }

  const cancelTo = customerId === null ? '/customers' : `/customers/${String(customerId)}`
  const owner = customerId === null ? null : result !== null && result.key === key ? result.owner : undefined

  return (
    <section aria-labelledby="vehicle-form-title" className="page">
      <h1 id="vehicle-form-title">New vehicle</h1>
      {owner === undefined ? (
        <p role="status">Loading owner...</p>
      ) : (
        <VehicleForm initialOwner={owner} submitLabel="Create vehicle" cancelTo={cancelTo} onSubmit={create} />
      )}
    </section>
  )
}

type EditResult = { id: number; vehicle: Vehicle; owner: Owner } | { id: number; error: string }

/** `/vehicles/:id/edit`: full replacement (`PUT`); choosing another owner transfers the vehicle. */
export function EditVehiclePage() {
  const navigate = useNavigate()
  const id = parseId(useParams().id)
  const [result, setResult] = useState<EditResult | null>(null)

  useEffect(() => {
    if (id === null) return
    const controller = new AbortController()
    getVehicle(id, controller.signal)
      .then(async (vehicle) => ({ vehicle, owner: await loadOwner(vehicle.customerId, controller.signal) }))
      .then(
        ({ vehicle, owner }) => {
          setResult({ id, vehicle, owner: { id: owner.id, fullName: owner.fullName } })
        },
        (error: unknown) => {
          if (controller.signal.aborted) return
          setResult({ id, error: error instanceof ApiError ? error.message : 'Loading the vehicle failed.' })
        },
      )
    return () => {
      controller.abort()
    }
  }, [id])

  async function save(vehicleId: number, previousOwner: Owner, request: VehicleRequest, owner: Owner) {
    const saved = await updateVehicle(vehicleId, request)
    const notice =
      owner.id === previousOwner.id
        ? `Vehicle ${vehicleName(saved)} was saved.`
        : `Vehicle ${vehicleName(saved)} was saved and now belongs to ${owner.fullName}.`
    void navigate(`/vehicles/${String(saved.id)}`, { state: { notice } })
  }

  const current = result !== null && result.id === id ? result : null
  const backTo = id === null ? '/customers' : `/vehicles/${String(id)}`

  let content
  if (id === null) {
    content = <p role="alert">The requested item was not found.</p>
  } else if (current === null) {
    content = <p role="status">Loading vehicle...</p>
  } else if ('error' in current) {
    content = (
      <p role="alert" className="form-error">
        {current.error}
      </p>
    )
  } else if (current.vehicle.deleted) {
    content = (
      <p role="alert" className="form-error">
        {vehicleName(current.vehicle)} was deleted and can no longer be edited.
      </p>
    )
  } else {
    const { vehicle, owner } = current
    content = (
      <VehicleForm
        initialValues={toValues(vehicle)}
        initialOwner={owner}
        submitLabel="Save changes"
        cancelTo={backTo}
        onSubmit={(request, chosen) => save(vehicle.id, owner, request, chosen)}
      />
    )
  }

  const editable = current !== null && 'vehicle' in current && !current.vehicle.deleted

  return (
    <section aria-labelledby="vehicle-form-title" className="page">
      <h1 id="vehicle-form-title">Edit vehicle</h1>
      {content}
      {!editable && <Link to={backTo}>Back</Link>}
    </section>
  )
}
