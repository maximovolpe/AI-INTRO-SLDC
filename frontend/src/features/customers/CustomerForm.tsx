import { useEffect, useState, type SubmitEvent } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { ApiError } from '../../api/errors'
import {
  createCustomer,
  CUSTOMER_LIMITS,
  getCustomer,
  updateCustomer,
  type Customer,
  type CustomerRequest,
} from './customersApi'

type CustomerField = keyof CustomerRequest

type FieldErrors = Partial<Record<CustomerField, string | undefined>>

const FIELDS: readonly CustomerField[] = ['fullName', 'phone', 'email']

const EMPTY: CustomerRequest = { fullName: '', phone: '', email: '' }

// Mirrors the server's `@Phone` (separators removed, optional +, 7 to 15 digits) and its email pattern; the server
// decides in the end, these only save a round trip.
const PHONE_SEPARATORS = /[\s\-()]/g
const PHONE_PATTERN = /^\+?\d{7,15}$/
const EMAIL_PATTERN = /^[^@\s]+@[^@\s]+\.[^@\s]+$/

function validate(values: CustomerRequest): FieldErrors {
  const errors: FieldErrors = {}
  const fullName = values.fullName.trim()
  if (fullName === '') errors.fullName = 'Enter the full name.'
  else if (fullName.length > CUSTOMER_LIMITS.fullName) {
    errors.fullName = `Use at most ${String(CUSTOMER_LIMITS.fullName)} characters.`
  }
  const phone = values.phone.trim()
  if (phone === '') errors.phone = 'Enter a phone number.'
  else if (phone.length > CUSTOMER_LIMITS.phone || !PHONE_PATTERN.test(phone.replace(PHONE_SEPARATORS, ''))) {
    errors.phone = 'Enter 7 to 15 digits, optionally starting with +.'
  }
  const email = values.email.trim()
  if (email.length > CUSTOMER_LIMITS.email) errors.email = `Use at most ${String(CUSTOMER_LIMITS.email)} characters.`
  else if (email !== '' && !EMAIL_PATTERN.test(email)) errors.email = 'Enter a valid email address or leave it empty.'
  return errors
}

function hasErrors(errors: FieldErrors): boolean {
  return FIELDS.some((field) => errors[field] !== undefined)
}

interface CustomerFormProps {
  initialValues?: CustomerRequest
  submitLabel: string
  /** Saves the values; a rejected `ApiError` is shown on the form (banner plus per-field server errors). */
  onSubmit: (values: CustomerRequest) => Promise<void>
}

const LABELS: Record<CustomerField, string> = { fullName: 'Full name', phone: 'Phone', email: 'Email (optional)' }

const INPUT_PROPS: Record<CustomerField, { type: string; autoComplete: string; maxLength: number }> = {
  fullName: { type: 'text', autoComplete: 'name', maxLength: CUSTOMER_LIMITS.fullName },
  phone: { type: 'tel', autoComplete: 'tel', maxLength: CUSTOMER_LIMITS.phone },
  email: { type: 'email', autoComplete: 'email', maxLength: CUSTOMER_LIMITS.email },
}

/** Create and edit form for a customer: validates on the client for convenience and shows the server's verdict. */
export function CustomerForm({ initialValues = EMPTY, submitLabel, onSubmit }: CustomerFormProps) {
  const [values, setValues] = useState<CustomerRequest>(initialValues)
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const errors = validate(values)
    setFieldErrors(errors)
    setFormError(null)
    if (hasErrors(errors)) return

    setSubmitting(true)
    try {
      await onSubmit({ fullName: values.fullName.trim(), phone: values.phone.trim(), email: values.email.trim() })
    } catch (error) {
      if (error instanceof ApiError) {
        setFieldErrors({
          fullName: error.fieldError('fullName'),
          phone: error.fieldError('phone'),
          email: error.fieldError('email'),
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
      {FIELDS.map((field) => {
        const id = `customer-${field}`
        const error = fieldErrors[field]
        return (
          <div key={field} className="form-field">
            <label htmlFor={id}>{LABELS[field]}</label>
            <input
              id={id}
              name={field}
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
        <Link to="/customers">Cancel</Link>
      </div>
    </form>
  )
}

export function NewCustomerPage() {
  const navigate = useNavigate()

  async function create(values: CustomerRequest) {
    const created = await createCustomer(values)
    void navigate('/customers', { state: { notice: `Customer ${created.fullName} was created.` } })
  }

  return (
    <section aria-labelledby="customer-form-title" className="page">
      <h1 id="customer-form-title">New customer</h1>
      <CustomerForm submitLabel="Create customer" onSubmit={create} />
    </section>
  )
}

function parseId(raw: string | undefined): number | null {
  if (raw === undefined || !/^\d+$/.test(raw)) return null
  const id = Number(raw)
  return Number.isSafeInteger(id) && id > 0 ? id : null
}

type LoadResult = { id: number; customer: Customer } | { id: number; error: string }

/** Loads the customer, then edits it with a full replacement (`PUT`). A deleted customer can no longer be edited. */
export function EditCustomerPage() {
  const navigate = useNavigate()
  const id = parseId(useParams().id)
  const [result, setResult] = useState<LoadResult | null>(null)

  useEffect(() => {
    if (id === null) return
    const controller = new AbortController()
    getCustomer(id, controller.signal).then(
      (customer) => {
        setResult({ id, customer })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({ id, error: error instanceof ApiError ? error.message : 'Loading the customer failed.' })
      },
    )
    return () => {
      controller.abort()
    }
  }, [id])

  async function save(customerId: number, values: CustomerRequest) {
    const saved = await updateCustomer(customerId, values)
    void navigate('/customers', { state: { notice: `Customer ${saved.fullName} was saved.` } })
  }

  const current = result !== null && result.id === id ? result : null

  // The form has its own Cancel link; every other state offers a way back.
  const editable = current !== null && 'customer' in current && !current.customer.deleted

  let content
  if (id === null) {
    content = <p role="alert">The requested item was not found.</p>
  } else if (current === null) {
    content = <p role="status">Loading customer...</p>
  } else if ('error' in current) {
    content = (
      <p role="alert" className="form-error">
        {current.error}
      </p>
    )
  } else if (current.customer.deleted) {
    content = (
      <p role="alert" className="form-error">
        {current.customer.fullName} was deleted and can no longer be edited.
      </p>
    )
  } else {
    const { customer } = current
    content = (
      <CustomerForm
        initialValues={{ fullName: customer.fullName, phone: customer.phone, email: customer.email ?? '' }}
        submitLabel="Save changes"
        onSubmit={(values) => save(customer.id, values)}
      />
    )
  }

  return (
    <section aria-labelledby="customer-form-title" className="page">
      <h1 id="customer-form-title">Edit customer</h1>
      {content}
      {!editable && <Link to="/customers">Back to customers</Link>}
    </section>
  )
}
