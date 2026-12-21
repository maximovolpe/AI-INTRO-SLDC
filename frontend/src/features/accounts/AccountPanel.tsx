import { useState, type SubmitEvent } from 'react'
import { ApiError } from '../../api/errors'
import { TextField } from '../../layout/TextField'
import { ACCOUNT_LIMITS, validatePassword, validateUsername, type AccountRequest } from './accountRules'

/** The members of `EmployeeAccountResponse` and `CustomerAccountResponse` the panel shows. */
export interface AccountSummary {
  username: string
  enabled: boolean
}

interface AccountPanelProps {
  /** Prefix of the element ids, unique on the page. */
  idPrefix: string
  /** The login as loaded with its owner; the panel keeps its own copy after changes. */
  account: AccountSummary | null
  /** Why a login cannot be created or enabled now (deleted customer, inactive employee), or `null` when it can. */
  blockedReason: string | null
  onCreate: (request: AccountRequest) => Promise<AccountSummary>
  onSetEnabled: (enabled: boolean) => Promise<AccountSummary>
}

type FieldErrors = Partial<Record<keyof AccountRequest, string | undefined>>

/**
 * Shows the owner's login and lets an ADMIN create one (username and password) or enable and disable it. There is no
 * password reset (Assumption 22). The server may still refuse (409 for a second login, a taken username, a deleted or
 * inactive owner); its message is shown as is.
 */
export function AccountPanel({ idPrefix, account: initialAccount, blockedReason, onCreate, onSetEnabled }: AccountPanelProps) {
  const [account, setAccount] = useState<AccountSummary | null>(initialAccount)
  const [values, setValues] = useState<AccountRequest>({ username: '', password: '' })
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const titleId = `${idPrefix}-login-title`

  async function create(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const errors = { username: validateUsername(values.username), password: validatePassword(values.password) }
    setFieldErrors(errors)
    setError(null)
    setNotice(null)
    if (errors.username !== undefined || errors.password !== undefined) return

    setBusy(true)
    try {
      const created = await onCreate(values)
      setAccount(created)
      setValues({ username: '', password: '' })
      setNotice(`Login ${created.username} was created.`)
    } catch (failure) {
      if (failure instanceof ApiError) {
        setFieldErrors({ username: failure.fieldError('username'), password: failure.fieldError('password') })
        setError(failure.message)
      } else {
        setError('Creating the login failed unexpectedly. Please try again.')
      }
      // The password is never kept after a failed attempt.
      setValues((previous) => ({ ...previous, password: '' }))
    } finally {
      setBusy(false)
    }
  }

  async function toggle(current: AccountSummary) {
    setBusy(true)
    setError(null)
    setNotice(null)
    try {
      const updated = await onSetEnabled(!current.enabled)
      setAccount(updated)
      setNotice(`Login ${updated.username} was ${updated.enabled ? 'enabled' : 'disabled'}.`)
    } catch (failure) {
      setError(failure instanceof ApiError ? failure.message : 'Changing the login failed. Please try again.')
    } finally {
      setBusy(false)
    }
  }

  let content
  if (account !== null) {
    const canToggle = account.enabled || blockedReason === null
    content = (
      <>
        <dl className="details">
          <dt>Username</dt>
          <dd>{account.username}</dd>
          <dt>Status</dt>
          <dd>{account.enabled ? 'Enabled' : 'Disabled'}</dd>
        </dl>
        {canToggle ? (
          <button
            type="button"
            disabled={busy}
            onClick={() => {
              void toggle(account)
            }}
          >
            {account.enabled ? 'Disable login' : 'Enable login'}
          </button>
        ) : (
          <p>{blockedReason}</p>
        )}
      </>
    )
  } else if (blockedReason !== null) {
    content = (
      <p>
        No login. {blockedReason}
      </p>
    )
  } else {
    content = (
      <form
        className="entity-form"
        aria-label="Create login"
        noValidate
        onSubmit={(event) => {
          void create(event)
        }}
      >
        <p>No login yet.</p>
        <TextField
          id={`${idPrefix}-username`}
          label="Username"
          value={values.username}
          onChange={(value) => {
            setValues((previous) => ({ ...previous, username: value }))
          }}
          error={fieldErrors.username}
          maxLength={ACCOUNT_LIMITS.usernameMax}
          autoComplete="off"
        />
        <TextField
          id={`${idPrefix}-password`}
          type="password"
          label="Password"
          value={values.password}
          onChange={(value) => {
            setValues((previous) => ({ ...previous, password: value }))
          }}
          error={fieldErrors.password}
          hint={`At least ${String(ACCOUNT_LIMITS.passwordMin)} characters.`}
          autoComplete="new-password"
        />
        <div className="form-actions">
          <button type="submit" disabled={busy}>
            {busy ? 'Creating...' : 'Create login'}
          </button>
        </div>
      </form>
    )
  }

  return (
    <section aria-labelledby={titleId} className="account-panel">
      <h2 id={titleId}>Login</h2>
      {notice !== null && (
        <p role="status" className="notice">
          {notice}
        </p>
      )}
      {error !== null && (
        <p role="alert" className="form-error">
          {error}
        </p>
      )}
      {content}
    </section>
  )
}
