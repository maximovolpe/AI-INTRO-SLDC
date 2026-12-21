import { useState, type SubmitEvent } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { ApiError } from '../../api/errors'
import { LoadedEntity } from '../../layout/LoadedEntity'
import { TextField } from '../../layout/TextField'
import { useEntity } from '../../layout/useEntity'
import { CATALOG_LIMITS, createPart, getPart, updatePart, type Part, type PartUpdate } from './catalogApi'
import { formatAmount, hasErrors, parseId, validateCode, validateMoney, validateName } from './catalogSupport'

type TextFieldName = 'sku' | 'name' | 'purchasePrice' | 'salePrice'

type FormValues = Record<TextFieldName, string> & { active: boolean }

type FieldErrors = Partial<Record<TextFieldName | 'active', string | undefined>>

const EMPTY: FormValues = { sku: '', name: '', purchasePrice: '', salePrice: '', active: true }

function validate(values: FormValues): FieldErrors {
  return {
    sku: validateCode(values.sku, 'SKU'),
    name: validateName(values.name),
    purchasePrice: validateMoney(values.purchasePrice),
    salePrice: validateMoney(values.salePrice),
  }
}

interface PartFormProps {
  initialValues?: FormValues
  /** The edit form also offers the active flag; a new part always starts active. */
  editing: boolean
  submitLabel: string
  /** Saves the values; a rejected `ApiError` is shown on the form (banner plus per-field server errors). */
  onSubmit: (values: PartUpdate) => Promise<void>
}

/** Create and edit form of a part with its purchase price (ADMIN only, never charged) and sale price. */
export function PartForm({ initialValues = EMPTY, editing, submitLabel, onSubmit }: PartFormProps) {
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
        sku: values.sku.trim(),
        name: values.name.trim(),
        purchasePrice: Number(values.purchasePrice.trim()),
        salePrice: Number(values.salePrice.trim()),
        active: values.active,
      })
    } catch (error) {
      if (error instanceof ApiError) {
        setFieldErrors({
          sku: error.fieldError('sku'),
          name: error.fieldError('name'),
          purchasePrice: error.fieldError('purchasePrice'),
          salePrice: error.fieldError('salePrice'),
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
        id="part-sku"
        label="SKU"
        value={values.sku}
        onChange={set('sku')}
        error={fieldErrors.sku}
        hint="Unique; stored in capitals, e.g. FILTER-OIL-01."
        maxLength={CATALOG_LIMITS.code}
      />
      <TextField
        id="part-name"
        label="Name"
        value={values.name}
        onChange={set('name')}
        error={fieldErrors.name}
        maxLength={CATALOG_LIMITS.name}
      />
      <TextField
        id="part-purchasePrice"
        label="Purchase price"
        value={values.purchasePrice}
        onChange={set('purchasePrice')}
        error={fieldErrors.purchasePrice}
        hint="What the shop pays; visible to administrators only."
        inputMode="decimal"
      />
      <TextField
        id="part-salePrice"
        label="Sale price"
        value={values.salePrice}
        onChange={set('salePrice')}
        error={fieldErrors.salePrice}
        hint="What a work order charges per unit."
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
        <Link to="/parts">Cancel</Link>
      </div>
    </form>
  )
}

export function NewPartPage() {
  const navigate = useNavigate()

  async function create(values: PartUpdate) {
    const { sku, name, purchasePrice, salePrice } = values
    const created = await createPart({ sku, name, purchasePrice, salePrice })
    void navigate('/parts', { state: { notice: `Part ${created.sku} was created.` } })
  }

  return (
    <section aria-labelledby="part-form-title" className="page">
      <h1 id="part-form-title">New part</h1>
      <PartForm editing={false} submitLabel="Create part" onSubmit={create} />
    </section>
  )
}

function toValues(part: Part): FormValues {
  return {
    sku: part.sku,
    name: part.name,
    purchasePrice: formatAmount(part.purchasePrice),
    salePrice: formatAmount(part.salePrice),
    active: part.active,
  }
}

/** Loads the part, then saves it with a full replacement (`PUT`), including the active flag. */
export function EditPartPage() {
  const navigate = useNavigate()
  const id = parseId(useParams().id)
  const state = useEntity(id, getPart, 'Loading the part failed.')

  async function save(partId: number, values: PartUpdate) {
    const saved = await updatePart(partId, values)
    void navigate('/parts', { state: { notice: `Part ${saved.sku} was saved.` } })
  }

  return (
    <section aria-labelledby="part-form-title" className="page">
      <h1 id="part-form-title">Edit part</h1>
      <LoadedEntity id={id} state={state} what="part" back={{ to: '/parts', label: 'Back to parts' }}>
        {(part) => (
          <PartForm
            initialValues={toValues(part)}
            editing
            submitLabel="Save changes"
            onSubmit={(values) => save(part.id, values)}
          />
        )}
      </LoadedEntity>
    </section>
  )
}
