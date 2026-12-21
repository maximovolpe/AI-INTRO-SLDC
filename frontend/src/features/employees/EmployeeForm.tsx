import { useState, type SubmitEvent } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { ApiError } from '../../api/errors'
import { LoadedEntity } from '../../layout/LoadedEntity'
import { ROLE_LABELS } from '../../layout/navigation'
import { TextField } from '../../layout/TextField'
import { useEntity } from '../../layout/useEntity'
import { AccountPanel } from '../accounts/AccountPanel'
import { ACCOUNT_LIMITS, validatePassword, validateUsername } from '../accounts/accountRules'
import { formatAmount, hasErrors, parseId, validateMoney } from '../catalog/catalogSupport'
import {
  createEmployee,
  createEmployeeAccount,
  EMPLOYEE_LIMITS,
  getEmployee,
  setEmployeeAccountEnabled,
  STAFF_ROLES,
  updateEmployee,
  type Employee,
  type EmployeeCreateRequest,
  type EmployeeUpdateRequest,
  type StaffRole,
} from './employeesApi'

interface FormValues {
  fullName: string
  role: StaffRole
  hourlyRate: string
  specialization: string
  active: boolean
  withLogin: boolean
  username: string
  password: string
}

type FieldName = 'fullName' | 'role' | 'hourlyRate' | 'specialization' | 'active' | 'username' | 'password'

type FieldErrors = Partial<Record<FieldName, string | undefined>>

const EMPTY: FormValues = {
  fullName: '',
  role: 'MECHANIC',
  hourlyRate: '',
  specialization: '',
  active: true,
  withLogin: true,
  username: '',
  password: '',
}

function validate(values: FormValues, creating: boolean): FieldErrors {
  const errors: FieldErrors = {}
  const fullName = values.fullName.trim()
  if (fullName === '') errors.fullName = 'Enter the full name.'
  else if (fullName.length > EMPLOYEE_LIMITS.fullName) {
    errors.fullName = `Use at most ${String(EMPLOYEE_LIMITS.fullName)} characters.`
  }
  errors.hourlyRate = validateMoney(values.hourlyRate)
  if (values.specialization.trim().length > EMPLOYEE_LIMITS.specialization) {
    errors.specialization = `Use at most ${String(EMPLOYEE_LIMITS.specialization)} characters.`
  }
  if (creating && values.withLogin) {
    errors.username = validateUsername(values.username)
    errors.password = validatePassword(values.password)
  }
  return errors
}

/** What the form hands to the page: the create or update body, depending on the mode. */
export type EmployeeFormResult = EmployeeCreateRequest & { active: boolean }

interface EmployeeFormProps {
  initialValues?: FormValues
  /** A new employee may get a login right away; an existing one manages it in the login panel. */
  creating: boolean
  submitLabel: string
  onSubmit: (values: EmployeeFormResult) => Promise<void>
}

/** Create and edit form of an employee (ADMIN or MECHANIC), with an optional login when creating. */
export function EmployeeForm({ initialValues = EMPTY, creating, submitLabel, onSubmit }: EmployeeFormProps) {
  const [values, setValues] = useState<FormValues>(initialValues)
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  function set(field: 'fullName' | 'hourlyRate' | 'specialization' | 'username' | 'password') {
    return (value: string) => {
      setValues((previous) => ({ ...previous, [field]: value }))
    }
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const errors = validate(values, creating)
    setFieldErrors(errors)
    setFormError(null)
    if (hasErrors(errors)) return

    setSubmitting(true)
    const specialization = values.specialization.trim()
    try {
      await onSubmit({
        fullName: values.fullName.trim(),
        role: values.role,
        hourlyRate: Number(values.hourlyRate.trim()),
        specialization: specialization === '' ? null : specialization,
        active: values.active,
        ...(creating && values.withLogin ? { account: { username: values.username, password: values.password } } : {}),
      })
    } catch (error) {
      if (error instanceof ApiError) {
        setFieldErrors({
          fullName: error.fieldError('fullName'),
          role: error.fieldError('role'),
          hourlyRate: error.fieldError('hourlyRate'),
          specialization: error.fieldError('specialization'),
          active: error.fieldError('active'),
          username: error.fieldError('account.username'),
          password: error.fieldError('account.password'),
        })
        setFormError(error.message)
      } else {
        setFormError('Saving failed unexpectedly. Please try again.')
      }
      // The password is never kept after a failed attempt.
      setValues((previous) => ({ ...previous, password: '' }))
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
        id="employee-fullName"
        label="Full name"
        value={values.fullName}
        onChange={set('fullName')}
        error={fieldErrors.fullName}
        maxLength={EMPLOYEE_LIMITS.fullName}
        autoComplete="off"
      />
      <div className="form-field">
        <label htmlFor="employee-role">Role</label>
        <select
          id="employee-role"
          value={values.role}
          aria-invalid={fieldErrors.role !== undefined}
          aria-describedby={fieldErrors.role !== undefined ? 'employee-role-error' : undefined}
          onChange={(event) => {
            const role = STAFF_ROLES.find((candidate) => candidate === event.target.value)
            if (role !== undefined) setValues((previous) => ({ ...previous, role }))
          }}
        >
          {STAFF_ROLES.map((role) => (
            <option key={role} value={role}>
              {ROLE_LABELS[role]}
            </option>
          ))}
        </select>
        {fieldErrors.role !== undefined && (
          <p id="employee-role-error" className="field-error">
            {fieldErrors.role}
          </p>
        )}
      </div>
      <TextField
        id="employee-hourlyRate"
        label="Hourly rate"
        value={values.hourlyRate}
        onChange={set('hourlyRate')}
        error={fieldErrors.hourlyRate}
        inputMode="decimal"
      />
      <TextField
        id="employee-specialization"
        label="Specialization (optional)"
        value={values.specialization}
        onChange={set('specialization')}
        error={fieldErrors.specialization}
        maxLength={EMPLOYEE_LIMITS.specialization}
      />
      {!creating && (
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
            Active
          </label>
          <span className="field-hint">Deactivating an employee also disables their login.</span>
          {fieldErrors.active !== undefined && <p className="field-error">{fieldErrors.active}</p>}
        </div>
      )}
      {creating && (
        <fieldset className="entity-form">
          <legend>Login</legend>
          <label>
            <input
              type="checkbox"
              checked={values.withLogin}
              onChange={(event) => {
                const checked = event.target.checked
                setValues((previous) => ({ ...previous, withLogin: checked }))
              }}
            />{' '}
            Create a login now
          </label>
          {values.withLogin && (
            <>
              <TextField
                id="employee-username"
                label="Username"
                value={values.username}
                onChange={set('username')}
                error={fieldErrors.username}
                maxLength={ACCOUNT_LIMITS.usernameMax}
                autoComplete="off"
              />
              <TextField
                id="employee-password"
                type="password"
                label="Password"
                value={values.password}
                onChange={set('password')}
                error={fieldErrors.password}
                hint={`At least ${String(ACCOUNT_LIMITS.passwordMin)} characters.`}
                autoComplete="new-password"
              />
            </>
          )}
        </fieldset>
      )}
      <div className="form-actions">
        <button type="submit" disabled={submitting}>
          {submitting ? 'Saving...' : submitLabel}
        </button>
        <Link to="/employees">Cancel</Link>
      </div>
    </form>
  )
}

export function NewEmployeePage() {
  const navigate = useNavigate()

  async function create(values: EmployeeFormResult) {
    const { active: _active, ...request } = values
    const created = await createEmployee(request)
    const login = created.account === null ? '' : ` with login ${created.account.username}`
    void navigate('/employees', { state: { notice: `Employee ${created.fullName} was created${login}.` } })
  }

  return (
    <section aria-labelledby="employee-form-title" className="page">
      <h1 id="employee-form-title">New employee</h1>
      <EmployeeForm creating submitLabel="Create employee" onSubmit={create} />
    </section>
  )
}

function toValues(employee: Employee): FormValues {
  return {
    ...EMPTY,
    fullName: employee.fullName,
    role: employee.role,
    hourlyRate: formatAmount(employee.hourlyRate),
    specialization: employee.specialization ?? '',
    active: employee.active,
    withLogin: false,
  }
}

/** Loads the employee, edits it with a full replacement (`PUT`) and manages its login in a separate panel. */
export function EditEmployeePage() {
  const navigate = useNavigate()
  const id = parseId(useParams().id)
  const state = useEntity(id, getEmployee, 'Loading the employee failed.')

  async function save(employeeId: number, values: EmployeeFormResult) {
    const request: EmployeeUpdateRequest = {
      fullName: values.fullName,
      role: values.role,
      hourlyRate: values.hourlyRate,
      specialization: values.specialization,
      active: values.active,
    }
    const saved = await updateEmployee(employeeId, request)
    void navigate('/employees', { state: { notice: `Employee ${saved.fullName} was saved.` } })
  }

  return (
    <section aria-labelledby="employee-form-title" className="page">
      <h1 id="employee-form-title">Edit employee</h1>
      <LoadedEntity id={id} state={state} what="employee" back={{ to: '/employees', label: 'Back to employees' }}>
        {(employee) => (
          <>
            <EmployeeForm
              initialValues={toValues(employee)}
              creating={false}
              submitLabel="Save changes"
              onSubmit={(values) => save(employee.id, values)}
            />
            <AccountPanel
              key={employee.id}
              idPrefix={`employee-${String(employee.id)}`}
              account={employee.account}
              blockedReason={employee.active ? null : 'Reactivate the employee before giving them a working login.'}
              onCreate={(request) => createEmployeeAccount(employee.id, request)}
              onSetEnabled={(enabled) => setEmployeeAccountEnabled(employee.id, enabled)}
            />
          </>
        )}
      </LoadedEntity>
    </section>
  )
}
