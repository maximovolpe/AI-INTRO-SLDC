import { useState, type SubmitEvent } from 'react'
import { Navigate, useLocation } from 'react-router'
import { ApiError } from '../api/errors'
import { useAuth } from './useAuth'

interface FieldErrors {
  username?: string | undefined
  password?: string | undefined
}

/** The path the visitor was sent away from, if `RequireRole` recorded one; anything else falls back to the start page. */
function redirectTarget(state: unknown): string {
  if (typeof state === 'object' && state !== null && 'from' in state) {
    const from = state.from
    if (typeof from === 'string' && from.startsWith('/') && !from.startsWith('//') && !from.startsWith('/login')) {
      return from
    }
  }
  return '/'
}

export function LoginPage() {
  const { user, login } = useAuth()
  const location = useLocation()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  if (user !== null) return <Navigate to={redirectTarget(location.state)} replace />

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const errors: FieldErrors = {}
    if (username.trim() === '') errors.username = 'Enter your username.'
    if (password === '') errors.password = 'Enter your password.'
    setFieldErrors(errors)
    setFormError(null)
    if (errors.username !== undefined || errors.password !== undefined) return

    setSubmitting(true)
    try {
      // On success the session change re-renders this page, which then redirects.
      await login(username.trim(), password)
    } catch (error) {
      setPassword('')
      if (error instanceof ApiError) {
        setFieldErrors({ username: error.fieldError('username'), password: error.fieldError('password') })
        setFormError(error.message)
      } else {
        setFormError('Signing in failed unexpectedly. Please try again.')
      }
      setSubmitting(false)
    }
  }

  return (
    <main className="login-page">
      <form
        className="login-form"
        onSubmit={(event) => {
          void submit(event)
        }}
        noValidate
        aria-labelledby="login-title"
      >
        <h1 id="login-title">Car Repair Station</h1>
        <p>Sign in to continue.</p>
        {formError !== null && (
          <p role="alert" className="form-error">
            {formError}
          </p>
        )}
        <label htmlFor="login-username">Username</label>
        <input
          id="login-username"
          name="username"
          autoComplete="username"
          value={username}
          maxLength={100}
          aria-invalid={fieldErrors.username !== undefined}
          aria-describedby={fieldErrors.username !== undefined ? 'login-username-error' : undefined}
          onChange={(event) => {
            setUsername(event.target.value)
          }}
        />
        {fieldErrors.username !== undefined && (
          <p id="login-username-error" className="field-error">
            {fieldErrors.username}
          </p>
        )}
        <label htmlFor="login-password">Password</label>
        <input
          id="login-password"
          name="password"
          type="password"
          autoComplete="current-password"
          value={password}
          maxLength={128}
          aria-invalid={fieldErrors.password !== undefined}
          aria-describedby={fieldErrors.password !== undefined ? 'login-password-error' : undefined}
          onChange={(event) => {
            setPassword(event.target.value)
          }}
        />
        {fieldErrors.password !== undefined && (
          <p id="login-password-error" className="field-error">
            {fieldErrors.password}
          </p>
        )}
        <button type="submit" disabled={submitting}>
          {submitting ? 'Signing in...' : 'Sign in'}
        </button>
      </form>
    </main>
  )
}
