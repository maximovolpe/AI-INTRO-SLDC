import { useState, type SubmitEvent } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { ApiError } from '../../api/errors'
import { LoadedEntity } from '../../layout/LoadedEntity'
import { TextField } from '../../layout/TextField'
import { useEntity } from '../../layout/useEntity'
import {
  CATALOG_LIMITS,
  createService,
  getService,
  updateService,
  type RepairService,
  type RepairServiceUpdate,
} from './catalogApi'
import { formatAmount, hasErrors, parseId, validateCode, validateHours, validateMoney, validateName } from './catalogSupport'

type TextFieldName = 'code' | 'name' | 'price' | 'standardHours'

type FormValues = Record<TextFieldName, string> & { active: boolean }

type FieldErrors = Partial<Record<TextFieldName | 'active', string | undefined>>

const EMPTY: FormValues = { code: '', name: '', price: '', standardHours: '', active: true }

function validate(values: FormValues): FieldErrors {
  return {
    code: validateCode(values.code, 'code'),
    name: validateName(values.name),
    price: validateMoney(values.price),
    standardHours: validateHours(values.standardHours),
  }
}

interface ServiceFormProps {
  initialValues?: FormValues
  /** The edit form also offers the active flag; a new service always starts active. */
  editing: boolean
  submitLabel: string
  /** Saves the values; a rejected `ApiError` is shown on the form (banner plus per-field server errors). */
  onSubmit: (values: RepairServiceUpdate) => Promise<void>
}

/** Create and edit form of a price-list service. The price is per job; the hours are informational only. */
export function ServiceForm({ initialValues = EMPTY, editing, submitLabel, onSubmit }: ServiceFormProps) {
  const [values, setValues] = useState<FormValues>(initialValues)
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  function set(field: TextFieldName) {
    return (value: string) => {
      setValues((previous) => ({ ...previous, [field]: value }))
    }
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const errors = validate(values)
    setFieldErrors(errors)
    setFormError(null)
    if (hasErrors(errors)) return

    setSubmitting(true)
    try {
      await onSubmit({
        code: values.code.trim(),
        name: values.name.trim(),
        price: Number(values.price.trim()),
        standardHours: Number(values.standardHours.trim()),
        active: values.active,
      })
    } catch (error) {
      if (error instanceof ApiError) {
        setFieldErrors({
          code: error.fieldError('code'),
          name: error.fieldError('name'),
          price: error.fieldError('price'),
          standardHours: error.fieldError('standardHours'),
          active: error.fieldError('active'),
        })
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
      <TextField
        id="service-code"
        label="Code"
        value={values.code}
        onChange={set('code')}
        error={fieldErrors.code}
        hint="Unique; stored in capitals, e.g. OIL-CHANGE."
        maxLength={CATALOG_LIMITS.code}
      />
      <TextField
        id="service-name"
        label="Name"
        value={values.name}
        onChange={set('name')}
        error={fieldErrors.name}
        maxLength={CATALOG_LIMITS.name}
      />
      <TextField
        id="service-price"
        label="Price per job"
        value={values.price}
        onChange={set('price')}
        error={fieldErrors.price}
        hint="Flat price for the whole job, not per hour."
        inputMode="decimal"
      />
      <TextField
        id="service-standardHours"
        label="Standard hours (informational)"
        value={values.standardHours}
        onChange={set('standardHours')}
        error={fieldErrors.standardHours}
        hint="For planning only; it does not change the price."
        inputMode="decimal"
      />
      {editing && (
        <div className="form-field">
          <label>
            <input
              type="checkbox"
              checked={values.active}
              onChange={(event) => {
                const checked = event.target.checked
                setValues((previous) => ({ ...previous, active: checked }))
              }}
            />{' '}
            Active (can be added to new work orders)
          </label>
          {fieldErrors.active !== undefined && <p className="field-error">{fieldErrors.active}</p>}
        </div>
      )}
      <div className="form-actions">
        <button type="submit" disabled={submitting}>
          {submitting ? 'Saving...' : submitLabel}
        </button>
        <Link to="/services">Cancel</Link>
      </div>
    </form>
  )
}

export function NewServicePage() {
  const navigate = useNavigate()

  async function create(values: RepairServiceUpdate) {
    const { code, name, standardHours, price } = values
    const created = await createService({ code, name, standardHours, price })
    void navigate('/services', { state: { notice: `Service ${created.code} was created.` } })
  }

  return (
    <section aria-labelledby="service-form-title" className="page">
      <h1 id="service-form-title">New service</h1>
      <ServiceForm editing={false} submitLabel="Create service" onSubmit={create} />
    </section>
  )
}

function toValues(service: RepairService): FormValues {
  return {
    code: service.code,
    name: service.name,
    price: formatAmount(service.price),
    standardHours: formatAmount(service.standardHours),
    active: service.active,
  }
}

/** Loads the service, then saves it with a full replacement (`PUT`), including the active flag. */
export function EditServicePage() {
  const navigate = useNavigate()
  const id = parseId(useParams().id)
  const state = useEntity(id, getService, 'Loading the service failed.')

  async function save(serviceId: number, values: RepairServiceUpdate) {
    const saved = await updateService(serviceId, values)
    void navigate('/services', { state: { notice: `Service ${saved.code} was saved.` } })
  }

  return (
    <section aria-labelledby="service-form-title" className="page">
      <h1 id="service-form-title">Edit service</h1>
      <LoadedEntity id={id} state={state} what="service" back={{ to: '/services', label: 'Back to services' }}>
        {(service) => (
          <ServiceForm
            initialValues={toValues(service)}
            editing
            submitLabel="Save changes"
            onSubmit={(values) => save(service.id, values)}
          />
        )}
      </LoadedEntity>
    </section>
  )
}
